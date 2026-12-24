package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.Attributes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.ManifestCost;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumFile;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;

/**
 * Looks into one jar in the mods folder and what it bundles, for {@link Discovery}. What it finds stays here until the
 * whole jar was looked into, so that one that can't be used, or that takes too much, leaves nothing behind but the reason.
 */
final class JarScan {
	private static final int MAX_DEPTH = 8;
	// For all that one jar in the mods folder bundles, at any depth.
	private static final int MAX_BUNDLED = 1024;
	private static final long MAX_BUNDLED_BYTES = 1L << 30;
	/** Files in them, whose names stay in memory while the mods are checked: the fullest real jar has 60,412 with its own. */
	private static final int MAX_ENTRIES = 1 << 18;
	/** For what their lists of files take, names and all: real jars' take 7 MB at most, their own included. */
	private static final int MAX_LISTS = 16 << 20;
	/** Mods in one jar and all it bundles, each of which gets its lines in the report: 47 at most in a real one. */
	private static final int MAX_MODS = 1024;
	/** For the descriptions of all these, parsed and kept for as long as the launch takes: real jars' take 154 KB at most. */
	private static final int MAX_DESCRIPTIONS = 4 << 20;
	/** What something found takes in memory besides the texts counted. */
	private static final int FOUND = 256;

	private final Platform platform;
	private final TranslationCache cache;
	/** Whether this launch is a client's. */
	private final boolean client;
	/** The name of the jar in the mods folder. */
	private final String outermost;
	private final ModLanguages.Allowance allowance = new ModLanguages.Allowance();
	private int entries;
	private long lists;
	/** What the manifests of the jar and of all it bundles cost Java. */
	private long manifests;
	private int declared;
	private int bundledJars;
	private long bundledBytes;
	private int descriptions;
	/** Of a jar that is no mod itself: what in it isn't supported. */
	private String libraryProblem;

	/** Read where the jar is given up, while this may still be looking into it. */
	final List<ModJar> mods = new CopyOnWriteArrayList<>();
	final List<Discovery.Refused> refused = new ArrayList<>();
	final Map<Candidate, String> unsupported = new LinkedHashMap<>();
	/** The constants that mods add to enums. */
	final Map<Candidate, List<EnumEntry>> enums = new HashMap<>();
	final List<NestedJars.Found<Discovery.Library>> bundled = new ArrayList<>();
	final List<ModLanguages.Offer> languages = new ArrayList<>();
	/** The jar, when it is used without being a mod or a language, as copied into the cache. */
	final List<Discovery.Library> carriers = new ArrayList<>();
	/** The jar, when it is no mod but a library that the platform lists all the same, whether or not it can be used. */
	JarTree library;
	/** Why the jar can't be used; null when it can. */
	String problem;
	/** Whether the jar is left out, as it is for the client only and this is a dedicated server: nothing else is kept. */
	boolean isLeftOut;

	JarScan(Platform platform, TranslationCache cache, String name, boolean client) {
		this.platform = platform;
		this.cache = cache;
		this.outermost = name;
		this.client = client;
	}

	/** @param sha the hash the jar had before */
	void look(Path jar, String sha) {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			checkUnchanged(jar, sha);
			countManifest(archive);
			if (isForClientOnly(archive)) {
				isLeftOut = true;
				return;
			}
			Attributes manifest = platform.mainSection(archive);
			boolean described = archive.contains(platform.metadataPath());
			boolean brings = archive.contains(Discovery.serviceFile(platform));
			String type = platform.dialect().type(JarTrees.kind(manifest), described, false, null);
			// The platform takes a library that brings a language for no mod, even one that describes mods.
			if (!described || !platform.dialect().isMod(type, brings)) {
				library(archive, jar, sha, outermost, manifest, brings);
			} else {
				Candidate candidate = candidate(archive, outermost, false, null, manifest);
				if (candidate == null) return;
				mods.add(new ModJar(candidate, jar, sha));
				nested(archive, sha, outermost, candidate, candidate.tree(), 1, true, type);
			}
		} catch (IOException | UncheckedIOException e) {
			problem = e.getMessage();
		}
	}

	/**
	 * Whether this is a dedicated server and the jar in the mods folder is one the platform does without there, with all it
	 * bundles. One whose description can't be read isn't: it is refused with the reason.
	 */
	private boolean isForClientOnly(SafeArchive archive) throws IOException {
		if (client || !platform.dialect().leavesOutClientOnly() || !archive.contains(platform.metadataPath())) return false;
		try {
			return platform.parseMetadata(Discovery.metadata(archive, platform), platform.mainSection(archive), archive::isOnClassPath).clientSideOnly();
		} catch (MetadataException e) {
			return false;
		}
	}

	private void countManifest(SafeArchive archive) throws ArchiveException {
		manifests += archive.manifestCost();
		if (manifests > ManifestCost.MAX) throw new ArchiveException("its manifest and those of the jars it bundles would cost Java too much time and memory");
	}

	/**
	 * What the platform's lists hold of a jar that Fabric Loader loads, and so this doesn't: null when it describes no mods
	 * of the platform, is left out on a server or can't be read.
	 *
	 * @param sha the hash the jar had before
	 */
	JarTree alongside(Path jar, String sha) {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			checkUnchanged(jar, sha);
			if (!archive.contains(platform.metadataPath()) || isForClientOnly(archive)) return null;
			JarTree tree = tree(archive, outermost, false, null);
			if (tree.mods().isEmpty()) return null;
			String type = platform.dialect().type(JarTrees.kind(Discovery.manifest(archive)), true, false, null);
			nested(archive, sha, outermost, null, tree, 1, false, type);
			return tree;
		} catch (IOException | UncheckedIOException e) {
			return null;
		}
	}

	/** What a jar bundles is kept under its hash, also for later launches. */
	private void checkUnchanged(Path jar, String sha) throws IOException {
		if (!cache.sha256(jar).equals(sha)) throw new ArchiveException("it changed while the game was starting; start the game again");
	}

	/** About how many bytes what was found takes. */
	long size() {
		long packages = languages.stream().mapToLong(offer -> offer.language().packages().stream().mapToLong(String::length).sum()).sum();
		int constants = enums.values().stream().mapToInt(List::size).sum();
		return descriptions + packages
				+ (long) FOUND * (constants + mods.size() + bundled.size() + bundledJars + languages.size() + refused.size() + unsupported.size());
	}

	/** A jar in the mods folder that is no mod: only one that brings a mod language, itself or in what it bundles, is of use. */
	private void library(SafeArchive archive, Path jar, String sha, String name, Attributes manifest, boolean brings) throws IOException {
		String kind = JarTrees.kind(manifest);
		libraryProblem = libraryProblem(archive, manifest);
		// Thrown once what the jar bundles is known: who needs a mod in it is to be told what became of the jar.
		String unread = null;
		List<ModLanguages.Provided> provided = List.of();
		if (brings && kind == null) {
			unread = "it brings a mod language, but its manifest doesn't call it a library, so the platform wouldn't read it";
		} else if (brings && platform.dialect().isPluginType(kind)) {
			try {
				provided = ModLanguages.read(archive, platform, Discovery.jarVersion(archive), allowance);
			} catch (ArchiveException e) {
				unread = e.getMessage();
			}
		}
		int languagesBefore = languages.size();
		JarTree tree = tree(archive, name, false, null);
		nested(archive, sha, name, null, tree, 1, true, platform.dialect().type(kind, archive.contains(platform.metadataPath()), false, null));
		// The platform reads no jar in the mods folder that doesn't say what it is, in its words, unless it describes mods.
		if (kind != null && platform.dialect().jarTypes().contains(kind)) library = tree;
		if (unread != null) throw new ArchiveException(unread);
		if (libraryProblem != null) throw new ArchiveException(libraryProblem);
		if (provided.isEmpty() && languages.size() == languagesBefore) throw new ArchiveException("it is a library and no mod, which isn't supported yet");
		// Kept under its hash, as what mods bundle is: it can't change while the game runs. A copy that is there is used as it is.
		Path stored = cache.storedNested(sha).orElse(null);
		if (stored == null) stored = cache.storeNested(out -> Files.copy(jar, out), sha, "");
		if (!TranslationCache.nestedSha(stored).equals(sha)) throw new ArchiveException("it changed while the game was starting; start the game again");
		if (provided.isEmpty()) carriers.add(new Discovery.Library(stored, null, platform.dialect().mixesFrom(kind)));
		else offer(archive, provided, stored, name, null);
	}

	private void offer(SafeArchive archive, List<ModLanguages.Provided> provided, Path jar, String source, NestedJars.Found<Discovery.Library> bundledAs)
			throws IOException {
		String packageVersion = Discovery.jarVersion(archive);
		List<String> packages = ModLanguages.packages(archive);
		for (ModLanguages.Provided one : provided) {
			Discovery.Language language = new Discovery.Language(one.name(), one.version(), one.provider(), jar, source, packageVersion, packages);
			languages.add(new ModLanguages.Offer(language, bundledAs));
		}
	}

	/** The jar's metadata, or null when it can't be used, which is then in {@link #refused} or {@link #unsupported()}. */
	private Candidate candidate(SafeArchive archive, String source, boolean nested, Candidate parent, Attributes manifest) throws IOException {
		try {
			ModFile file = platform.parseMetadata(description(Discovery.metadata(archive, platform)), manifest, archive::isOnClassPath);
			declared += file.mods().size();
			if (declared > MAX_MODS) throw new ArchiveException("it holds more than " + MAX_MODS + " mods");
			JarTree tree = JarTrees.of(archive, fileName(source), file.mods(), platform.dialect(), nested, null);
			Candidate candidate = new Candidate(file, source, nested, outermost, parent, tree);
			String reason = platform.dialect().manifestProblem(manifest);
			if (reason == null) reason = file.refusal();
			if (reason == null) reason = unsupportedFile(archive);
			if (reason == null) reason = enums(archive, file, candidate);
			if (reason == null) return candidate;
			unsupported.put(candidate, reason);
		} catch (MetadataException e) {
			refused.add(new Discovery.Refused(source, e.getMessage(), List.of()));
		}
		return null;
	}

	/**
	 * Keeps the constants that the jar's mods add to enums. Whether the enums can take them is seen when the mod is checked.
	 *
	 * @return why the platform would not take a file that lists them, or null
	 */
	private String enums(SafeArchive archive, ModFile file, Candidate candidate) throws ArchiveException {
		List<String> problems = new ArrayList<>();
		List<EnumEntry> added = new ArrayList<>();
		for (ModFile.Mod mod : file.mods()) {
			if (mod.enumExtensions() == null) continue;
			String text = Discovery.enumFile(archive, mod);
			if (text == null) {
				problems.add(EnumFile.missing(mod.enumExtensions(), mod.id()));
				continue;
			}
			EnumFile.Read read = EnumFile.parse(description(text), mod.id(), mod.enumExtensions());
			problems.addAll(read.problems());
			added.addAll(read.entries());
		}
		if (!problems.isEmpty()) return Verdict.shorten(problems);
		if (!added.isEmpty()) enums.put(candidate, added);
		return null;
	}

	/** What the jar relies on that Fabricated-FML doesn't do, so that it would not work as its author means it to. */
	private String unsupportedFile(SafeArchive archive) {
		return platform.unsupported().entrySet().stream().filter(entry -> archive.contains(entry.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
	}

	/** Why a jar that is used without being a mod can't be; null when it can. */
	private String libraryProblem(SafeArchive archive, Attributes manifest) {
		String reason = platform.dialect().manifestProblem(manifest);
		return reason != null ? reason : unsupportedFile(archive);
	}

	/** Counts what is about to be parsed: a jar may list one it bundles again and again. */
	private String description(String text) throws ArchiveException {
		descriptions += text.length();
		if (descriptions > MAX_DESCRIPTIONS) throw new ArchiveException("the descriptions of the jars it bundles are too long");
		return text;
	}

	/** The tree of a jar of which no candidate is made; see {@link JarTrees#of} for where it is. */
	private JarTree tree(SafeArchive archive, String source, boolean bundled, String around) throws IOException {
		List<ModFile.Mod> mods = archive.contains(platform.metadataPath())
				? JarTrees.mods(platform, archive, description(Discovery.metadata(archive, platform))) : List.of();
		return JarTrees.of(archive, fileName(source), mods, platform.dialect(), bundled, around);
	}

	private static String fileName(String source) {
		int bundled = source.lastIndexOf(" > ");
		return bundled < 0 ? source : source.substring(bundled + 3);
	}

	/**
	 * Looks into what a jar bundles.
	 *
	 * @param into the jar's tree, which gets one for each of these
	 * @param used whether what is found here is loaded. Where it isn't, only the tree is built, and nothing is a problem but
	 *             too much of it
	 * @param around the jar's type, which tells what the platform takes those for that don't say
	 */
	private void nested(SafeArchive archive, String sha, String source, Candidate parent, JarTree into, int depth, boolean used, String around)
			throws IOException {
		if (!archive.contains(NestedJars.METADATA_PATH)) return;
		List<NestedJar> jars;
		try {
			jars = NestedJars.parse(description(new String(archive.read(NestedJars.METADATA_PATH, NestedJars.MAX_LENGTH), StandardCharsets.UTF_8)));
		} catch (MetadataException e) {
			if (!used) return;
			throw new ArchiveException(e.getMessage(), e);
		}
		for (NestedJar jar : jars) {
			Fence.check();
			// The platform has its own copy of these, but FML counts one that a jar bundles all the same.
			boolean use = used && !platform.suppliedLibraries().contains(jar.group() + ":" + jar.artifact());
			boolean there = archive.contains(jar.path());
			if (!use && (depth > MAX_DEPTH || !there)) continue;
			if (depth > MAX_DEPTH) throw new ArchiveException("it bundles jars more than " + MAX_DEPTH + " deep");
			if (!there) throw new ArchiveException("it lists the bundled jar " + jar.path() + ", which isn't there");
			Path stored = cache.nested(sha, jar.path()).orElse(null);
			if (stored == null) stored = cache.storeNested(archive.read(jar.path()), sha, jar.path());
			// A list may name one jar again and again, and each of those may do the same.
			bundledBytes += Files.size(stored);
			if (++bundledJars > MAX_BUNDLED) throw new ArchiveException("it bundles more than " + MAX_BUNDLED + " jars");
			if (bundledBytes > MAX_BUNDLED_BYTES) throw new ArchiveException("the jars it bundles are too large");
			String name = source + " > " + jar.path().substring(jar.path().lastIndexOf('/') + 1);
			try (SafeArchive inner = openBundled(stored, name)) {
				entries += inner.entryNames().size();
				lists += inner.listBytes();
				if (entries > MAX_ENTRIES || lists > MAX_LISTS) throw new ArchiveException("the jars it bundles hold too many files");
				countManifest(inner);
				Candidate self = parent;
				JarTree tree = null;
				boolean below = use;
				Attributes manifest = use ? manifest(inner, name) : Discovery.manifest(inner);
				boolean described = inner.contains(platform.metadataPath());
				String type = platform.dialect().type(JarTrees.kind(manifest), described, true, around);
				if (use) {
					// What FML puts on its plugin layer, the only place it looks for mod languages.
					boolean brings = platform.dialect().isPluginType(type) && inner.contains(Discovery.serviceFile(platform));
					// Even with a Fabric side: Fabric Loader doesn't look into a jar that is no Fabric mod.
					if (described && platform.dialect().isMod(type, brings)) {
						self = candidate(inner, name, true, parent, manifest);
						if (self != null) {
							tree = self.tree();
							mods.add(new ModJar(self, stored, TranslationCache.nestedSha(stored)));
						} else {
							// What a mod that can't be used bundles isn't used either.
							below = false;
						}
					} else {
						bundledLibrary(inner, jar, new Discovery.Library(stored, parent, platform.dialect().mixesFrom(type)), name, manifest, brings);
					}
				}
				if (tree == null) tree = tree(inner, name, true, around);
				into.bundle(jar, tree);
				nested(inner, TranslationCache.nestedSha(stored), name, self, tree, depth + 1, below, type);
			}
		}
	}

	private Attributes manifest(SafeArchive inner, String name) throws IOException {
		try {
			return platform.mainSection(inner);
		} catch (ArchiveException e) {
			throw new ArchiveException(unusable(name, e.getMessage()), e);
		}
	}

	private static SafeArchive openBundled(Path stored, String name) throws ArchiveException {
		try {
			return SafeArchive.open(stored, ArchiveLimits.DEFAULTS);
		} catch (ArchiveException e) {
			throw new ArchiveException(unusable(name, e.getMessage()), e);
		}
	}

	static String unusable(String name, String reason) {
		return "its bundled jar " + fileName(name) + " can't be used: " + reason;
	}

	private void bundledLibrary(SafeArchive inner, NestedJar jar, Discovery.Library library, String name, Attributes manifest, boolean brings)
			throws IOException {
		String reason = libraryProblem(inner, manifest);
		List<ModLanguages.Provided> provided = List.of();
		if (reason == null && brings) {
			try {
				provided = ModLanguages.read(inner, platform, Discovery.jarVersion(inner), allowance);
			} catch (ArchiveException e) {
				reason = e.getMessage();
			}
		}
		NestedJars.Found<Discovery.Library> found = new NestedJars.Found<>(jar, name, outermost, library);
		bundled.add(found);
		if (!provided.isEmpty()) offer(inner, provided, library.path(), name, found);
		if (reason == null) return;
		Candidate parent = library.parent();
		reason = unusable(name, reason);
		if (parent == null) {
			if (libraryProblem == null) libraryProblem = reason;
		} else {
			unsupported.putIfAbsent(parent, reason);
			mods.removeIf(mod -> mod.candidate().equals(parent));
		}
	}
}
