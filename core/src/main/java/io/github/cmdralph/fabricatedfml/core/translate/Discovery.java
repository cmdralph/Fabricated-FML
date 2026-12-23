package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumFile;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the platform's mods among jars, and what they bundle. Reads bytes only, each jar behind {@link SafeArchive}. */
public final class Discovery {
	private static final String FABRIC_METADATA = "fabric.mod.json";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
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
	/** For the first section of a manifest: real ones' take 6 KB at most. */
	private static final int MAX_MANIFEST = 64 << 10;

	/** A jar that can't be used. {@code known} are those of its mods that were found before that turned out. */
	public record Refused(String file, String reason, List<Candidate> known) {
		public Refused {
			reason = Lines.clean(reason, 8000);
			known = List.copyOf(known);
		}
	}

	/** @param parent the jar that bundles it */
	public record Library(Path path, Candidate parent) {
	}

	private final Platform platform;
	private final TranslationCache cache;
	private final List<ModJar> mods = new ArrayList<>();
	private final List<Refused> refused = new ArrayList<>();
	private final Map<Candidate, String> unsupported = new LinkedHashMap<>();
	private final List<NestedJars.Found<Library>> bundled = new ArrayList<>();
	private final Map<Candidate, List<EnumEntry>> enums = new HashMap<>();
	/** Of the jar that is being looked into: the name of the one in the mods folder. */
	private String outermost;
	private int entries;
	private long lists;
	private int declared;
	private int bundledJars;
	private long bundledBytes;
	private int descriptions;
	/** Of a jar that is no mod itself: what in it isn't supported. */
	private String libraryProblem;

	public Discovery(Platform platform, TranslationCache cache) {
		this.platform = platform;
		this.cache = cache;
	}

	/**
	 * Whether a jar is for this platform and has no Fabric side, which would be the one to use. It only looks for what marks
	 * one: a jar that is for the platform but isn't safe to read has to be refused by {@link #add}, not passed over.
	 */
	public static boolean isCandidate(Path jar, Platform platform) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			if (hasFile(zip, FABRIC_METADATA)) return false;
			return hasFile(zip, platform.metadataPath()) || platform.unsupported().keySet().stream().anyMatch(name -> hasFile(zip, name)) || hasKind(zip);
		} catch (IOException | IllegalArgumentException e) {
			return false; // no jar, so nothing says whose it is
		}
	}

	/** A library or a part of the platform's launcher says what it is in its manifest. */
	private static boolean hasKind(ZipFile zip) throws IOException {
		ZipEntry entry = zip.getEntry(MANIFEST);
		if (entry == null) return false;
		try (InputStream in = zip.getInputStream(entry)) {
			Attributes attributes = attributes(in.readNBytes(MAX_MANIFEST + 1));
			return attributes != null && attributes.getValue("FMLModType") != null;
		}
	}

	/** A name also finds the folder of that name. */
	private static boolean hasFile(ZipFile zip, String name) {
		ZipEntry entry = zip.getEntry(name);
		return entry != null && entry.getName().equals(name);
	}

	/**
	 * The platform's mods in a jar that Fabric Loader loads as a Fabric mod, id to version: the same mods, though the ids
	 * may differ. Empty when it is for Fabric alone or can't be read.
	 */
	public static Map<String, String> alsoFor(Path jar, Platform platform) {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			if (!archive.contains(platform.metadataPath()) || !archive.contains(FABRIC_METADATA)) return Map.of();
			Map<String, String> versions = new LinkedHashMap<>();
			for (ModFile.Mod mod : ModsTomlParser.parse(metadata(archive, platform), jarVersion(archive)).mods()) {
				versions.put(mod.id(), mod.version());
			}
			return versions;
		} catch (IOException | MetadataException e) {
			return Map.of();
		}
	}

	/** Whether the mod's jar is still the one that was found. */
	boolean isAsFound(ModJar mod) {
		return cache.isStill(mod.path(), mod.sha256());
	}

	/** Adds a jar from the mods folder that {@link #isCandidate}. */
	public void add(Path jar) {
		try {
			// Before the jar is looked into: one replaced from here on no longer has this hash when it is translated.
			add(jar, cache.sha256(jar));
		} catch (IOException e) {
			refused.add(new Refused(jar.getFileName().toString(), "the jar can't be used: " + e.getMessage(), List.of()));
		}
	}

	/** @param sha the hash the jar had before */
	void add(Path jar, String sha) {
		String name = jar.getFileName().toString();
		int modsBefore = mods.size();
		int bundledBefore = bundled.size();
		outermost = name;
		entries = 0;
		lists = 0;
		declared = 0;
		bundledJars = 0;
		bundledBytes = 0;
		descriptions = 0;
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			// What it bundles is kept under its hash, also for later launches.
			if (!cache.sha256(jar).equals(sha)) throw new ArchiveException("it changed while the game was starting; start the game again");
			if (!archive.contains(platform.metadataPath())) {
				libraryProblem = unsupportedFile(archive);
				nested(archive, sha, name, null, 1);
				throw new ArchiveException(libraryProblem != null ? libraryProblem : "it is a library and no mod, which isn't supported yet");
			}
			Candidate candidate = candidate(archive, name, false);
			if (candidate == null) return;
			mods.add(new ModJar(candidate, jar, sha));
			nested(archive, sha, name, candidate, 1);
		} catch (IOException e) {
			// Without all of its parts none of them is used.
			List<ModJar> found = mods.subList(modsBefore, mods.size());
			List<Candidate> known = found.stream().map(ModJar::candidate).toList();
			found.clear();
			bundled.subList(bundledBefore, bundled.size()).clear();
			refused.add(new Refused(name, "the jar can't be used: " + e.getMessage(), known));
		}
	}

	/** The jar's metadata, or null when it can't be used, which is then in {@link #refused} or {@link #unsupported()}. */
	private Candidate candidate(SafeArchive archive, String source, boolean nested) throws IOException {
		try {
			ModFile file = ModsTomlParser.parse(description(metadata(archive, platform)), jarVersion(archive));
			declared += file.mods().size();
			if (declared > MAX_MODS) throw new ArchiveException("it holds more than " + MAX_MODS + " mods");
			Candidate candidate = new Candidate(file, source, nested, outermost);
			String reason = unsupportedFile(archive);
			if (reason == null) reason = enums(archive, file, candidate);
			if (reason == null) return candidate;
			unsupported.put(candidate, reason);
		} catch (MetadataException e) {
			refused.add(new Refused(source, e.getMessage(), List.of()));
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
		List<EnumEntry> entries = new ArrayList<>();
		for (ModFile.Mod mod : file.mods()) {
			if (mod.enumExtensions() == null) continue;
			String text = enumFile(archive, mod);
			if (text == null) {
				problems.add(EnumFile.missing(mod.enumExtensions(), mod.id()));
				continue;
			}
			EnumFile.Read read = EnumFile.parse(description(text), mod.id(), mod.enumExtensions());
			problems.addAll(read.problems());
			entries.addAll(read.entries());
		}
		if (!problems.isEmpty()) return Verdict.shorten(problems);
		if (!entries.isEmpty()) enums.put(candidate, entries);
		return null;
	}

	/** The text of the file a mod names for its constants, or null when the jar has none there. */
	private static String enumFile(SafeArchive archive, ModFile.Mod mod) throws ArchiveException {
		String path = EnumFile.normalize(mod.enumExtensions());
		byte[] data = path == null ? null : archive.read(path, EnumFile.MAX_LENGTH);
		return data == null ? null : new String(data, StandardCharsets.UTF_8);
	}

	/** The constants of a jar whose files were taken before. */
	static List<EnumEntry> enumEntries(SafeArchive archive, ModFile file, Consumer<String> problems) {
		List<EnumEntry> entries = new ArrayList<>();
		for (ModFile.Mod mod : file.mods()) {
			if (mod.enumExtensions() == null) continue;
			try {
				String text = enumFile(archive, mod);
				if (text != null) entries.addAll(EnumFile.parse(text, mod.id(), mod.enumExtensions()).entries());
			} catch (ArchiveException e) {
				problems.accept(EnumFile.unreadable(mod.enumExtensions(), mod.id(), e.getMessage()));
			}
		}
		return entries;
	}

	/** Those of the classes that the jar has; none where it can't be opened any more, which translating it finds. */
	static Set<String> classesAmong(Path jar, Set<String> classes) {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			return archive.classEntryNames().stream().map(entry -> entry.substring(0, entry.length() - ".class".length()))
					.filter(classes::contains).collect(Collectors.toSet());
		} catch (IOException e) {
			return Set.of();
		}
	}

	/** The constants that the jar's mods add to enums. */
	public List<EnumEntry> enumEntries(Candidate candidate) {
		return List.copyOf(enums.getOrDefault(candidate, List.of()));
	}

	/** What the jar relies on that Fabricated-FML doesn't do, so that it would not work as its author means it to. */
	private String unsupportedFile(SafeArchive archive) {
		return platform.unsupported().entrySet().stream().filter(entry -> archive.contains(entry.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
	}

	private static String metadata(SafeArchive archive, Platform platform) throws ArchiveException {
		return new String(archive.read(platform.metadataPath(), ModsTomlParser.MAX_LENGTH), StandardCharsets.UTF_8);
	}

	/** Counts what is about to be parsed: a jar may list one it bundles again and again. */
	private String description(String text) throws ArchiveException {
		descriptions += text.length();
		if (descriptions > MAX_DESCRIPTIONS) throw new ArchiveException("the descriptions of the jars it bundles are too long");
		return text;
	}

	private static String jarVersion(SafeArchive archive) throws IOException {
		if (!archive.contains(MANIFEST)) return null;
		try {
			Attributes attributes = attributes(archive.readStart(MANIFEST, MAX_MANIFEST + 1));
			return attributes == null ? null : attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
		} catch (ArchiveException e) {
			throw e;
		} catch (IOException e) {
			return null; // a manifest nobody can read names no version
		}
	}

	/** Those of a manifest's first section: a large one's others, one for each entry, take long to parse. Null when even that is too long. */
	private static Attributes attributes(byte[] manifest) throws IOException {
		int length = firstSection(manifest);
		return length > MAX_MANIFEST ? null : new Manifest(new ByteArrayInputStream(manifest, 0, length)).getMainAttributes();
	}

	/** How many bytes the manifest's main section takes, with the empty line that ends it. */
	private static int firstSection(byte[] manifest) {
		for (int i = 0; i < manifest.length; i++) {
			if (manifest[i] != '\n' && manifest[i] != '\r') continue;
			int next = manifest[i] == '\r' && i + 1 < manifest.length && manifest[i + 1] == '\n' ? i + 2 : i + 1;
			if (next < manifest.length && (manifest[next] == '\n' || manifest[next] == '\r')) return next + 1;
		}
		return manifest.length;
	}

	private void nested(SafeArchive archive, String sha, String source, Candidate parent, int depth) throws IOException {
		if (!archive.contains(NestedJars.METADATA_PATH)) return;
		List<NestedJar> jars;
		try {
			jars = NestedJars.parse(description(new String(archive.read(NestedJars.METADATA_PATH, NestedJars.MAX_LENGTH), StandardCharsets.UTF_8)));
		} catch (MetadataException e) {
			throw new ArchiveException(e.getMessage(), e);
		}
		for (NestedJar jar : jars) {
			if (platform.suppliedLibraries().contains(jar.group() + ":" + jar.artifact())) continue;
			if (depth > MAX_DEPTH) throw new ArchiveException("it bundles jars more than " + MAX_DEPTH + " deep");
			if (!archive.contains(jar.path())) throw new ArchiveException("it lists the bundled jar " + jar.path() + ", which isn't there");
			Path stored = cache.nested(sha, jar.path()).orElse(null);
			if (stored == null) stored = cache.storeNested(archive.read(jar.path()), sha, jar.path());
			// A list may name one jar again and again, and each of those may do the same.
			bundledBytes += Files.size(stored);
			if (++bundledJars > MAX_BUNDLED) throw new ArchiveException("it bundles more than " + MAX_BUNDLED + " jars");
			if (bundledBytes > MAX_BUNDLED_BYTES) throw new ArchiveException("the jars it bundles are too large");
			String name = source + " > " + jar.path().substring(jar.path().lastIndexOf('/') + 1);
			try (SafeArchive inner = SafeArchive.open(stored, ArchiveLimits.DEFAULTS)) {
				entries += inner.entryNames().size();
				lists += inner.listBytes();
				if (entries > MAX_ENTRIES || lists > MAX_LISTS) throw new ArchiveException("the jars it bundles hold too many files");
				Candidate self = parent;
				// Even with a Fabric side: Fabric Loader doesn't look into a jar that is no Fabric mod.
				if (inner.contains(platform.metadataPath())) {
					self = candidate(inner, name, true);
					if (self == null) continue;
					mods.add(new ModJar(self, stored, TranslationCache.nestedSha(stored)));
				} else {
					bundled.add(new NestedJars.Found<>(jar, name, outermost, new Library(stored, parent)));
					String reason = unsupportedFile(inner);
					if (reason != null) reason = "its bundled jar " + name.substring(name.lastIndexOf(" > ") + 3) + " can't be used: " + reason;
					if (reason != null && parent == null) {
						if (libraryProblem == null) libraryProblem = reason;
					} else if (reason != null) {
						unsupported.putIfAbsent(parent, reason);
						mods.removeIf(mod -> mod.candidate().equals(parent));
					}
				}
				nested(inner, TranslationCache.nestedSha(stored), name, self, depth + 1);
			}
		}
	}

	public List<ModJar> mods() {
		return List.copyOf(mods);
	}

	public List<Refused> refused() {
		return List.copyOf(refused);
	}

	/** The jars that rely on what Fabricated-FML doesn't do, with the reason. */
	public Map<Candidate, String> unsupported() {
		return Collections.unmodifiableMap(unsupported);
	}

	/**
	 * The libraries these jars bundle, one copy of each, for the class path.
	 *
	 * @param broken gets each jar whose copy of a library no other copy can stand in for, with the reason
	 */
	public List<Library> libraries(List<Candidate> loaded, Map<Candidate, String> broken) {
		Set<Candidate> alive = new HashSet<>(loaded);
		NestedJars.Selection<Library> selection = NestedJars.select(bundled.stream().filter(found -> alive.contains(found.handle().parent())).toList());
		selection.unmet().forEach(unmet -> broken.putIfAbsent(unmet.request().handle().parent(), unmet.reason()));
		Set<Path> seen = new HashSet<>();
		return selection.chosen().stream().map(NestedJars.Found::handle).filter(library -> seen.add(library.path())).toList();
	}
}
