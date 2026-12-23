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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the platform's mods among jars, and what they bundle. Reads bytes only, each jar behind {@link SafeArchive}. */
public final class Discovery {
	/** Why a mod with enum extensions is left out. */
	public static final String ADDS_ENUM_VALUES = "it adds values to enums, which isn't supported yet";
	private static final String FABRIC_METADATA = "fabric.mod.json";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
	/** How a manifest calls a jar that the platform takes for a library rather than a mod. */
	private static final String LIBRARY = "LIBRARY";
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

	/** @param parent the jar that bundles it; null for one that no mod does */
	public record Library(Path path, Candidate parent) {
	}

	/**
	 * A mod language that a jar brings.
	 *
	 * @param provider       the class that is the language
	 * @param jar            the jar it is in, which goes on the class path
	 * @param source         what the player sees of where it is
	 * @param packageVersion the version the jar's manifest gives its packages, or null
	 * @param packages       the packages in the jar
	 */
	public record Language(String name, String version, String provider, Path jar, String source, String packageVersion, List<String> packages) {
		public Language {
			packages = List.copyOf(packages);
		}
	}

	private final Platform platform;
	private final TranslationCache cache;
	private final List<ModJar> mods = new ArrayList<>();
	private final List<Refused> refused = new ArrayList<>();
	private final Map<Candidate, String> unsupported = new LinkedHashMap<>();
	private final List<NestedJars.Found<Library>> bundled = new ArrayList<>();
	private final List<ModLanguages.Offer> languages = new ArrayList<>();
	/** The jars in the mods folder that are used without being a mod or a language, as copied into the cache. */
	private final List<Path> carriers = new ArrayList<>();
	/** What a jar that brings a language bundles: there whichever of its mods load, as the language may need it. */
	private final Set<Path> kept = new HashSet<>();
	private final Set<String> unmet = new LinkedHashSet<>();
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
			return hasFile(zip, platform.metadataPath()) || hasFile(zip, serviceFile(platform))
					|| platform.unsupported().keySet().stream().anyMatch(name -> hasFile(zip, name)) || hasKind(zip);
		} catch (IOException | IllegalArgumentException e) {
			return false; // no jar, so nothing says whose it is
		}
	}

	private static String serviceFile(Platform platform) {
		return "META-INF/services/" + platform.languageService();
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
		int languagesBefore = languages.size();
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
			String kind = modType(archive);
			boolean brings = archive.contains(serviceFile(platform));
			// The platform takes a library that brings a language for no mod, even one that describes mods.
			if (!archive.contains(platform.metadataPath()) || LIBRARY.equals(kind) && brings) {
				library(archive, jar, sha, name, kind, brings);
			} else {
				Candidate candidate = candidate(archive, name, false);
				if (candidate == null) return;
				mods.add(new ModJar(candidate, jar, sha));
				nested(archive, sha, name, candidate, 1);
			}
			if (languages.size() > languagesBefore) bundled.subList(bundledBefore, bundled.size()).forEach(found -> kept.add(found.handle().path()));
		} catch (IOException e) {
			// Without all of its parts none of them is used.
			List<ModJar> found = mods.subList(modsBefore, mods.size());
			List<Candidate> known = found.stream().map(ModJar::candidate).toList();
			found.clear();
			bundled.subList(bundledBefore, bundled.size()).clear();
			languages.subList(languagesBefore, languages.size()).clear();
			refused.add(new Refused(name, "the jar can't be used: " + e.getMessage(), known));
		}
	}

	/** A jar in the mods folder that is no mod: only one that brings a mod language, itself or in what it bundles, is of use. */
	private void library(SafeArchive archive, Path jar, String sha, String name, String kind, boolean brings) throws IOException {
		libraryProblem = unsupportedFile(archive);
		if (brings && kind == null) {
			throw new ArchiveException("it brings a mod language, but its manifest doesn't call it a library, so the platform wouldn't read it");
		}
		List<ModLanguages.Provided> provided = brings && LIBRARY.equals(kind)
				? ModLanguages.read(archive, platform.languageService(), jarVersion(archive))
				: List.of();
		int languagesBefore = languages.size();
		nested(archive, sha, name, null, 1);
		if (libraryProblem != null) throw new ArchiveException(libraryProblem);
		if (provided.isEmpty() && languages.size() == languagesBefore) throw new ArchiveException("it is a library and no mod, which isn't supported yet");
		// Kept under its hash, as what mods bundle is: it can't change while the game runs.
		Path stored = cache.storeNested(out -> Files.copy(jar, out), sha, "");
		if (!TranslationCache.nestedSha(stored).equals(sha)) throw new ArchiveException("it changed while the game was starting; start the game again");
		if (provided.isEmpty()) carriers.add(stored);
		else offer(archive, provided, stored, name, null);
	}

	private void offer(SafeArchive archive, List<ModLanguages.Provided> provided, Path jar, String source, NestedJars.Found<Path> bundledAs)
			throws IOException {
		String packageVersion = jarVersion(archive);
		List<String> packages = ModLanguages.packages(archive);
		for (ModLanguages.Provided one : provided) {
			Language language = new Language(one.name(), one.version(), one.provider(), jar, source, packageVersion, packages);
			languages.add(new ModLanguages.Offer(language, bundledAs));
		}
	}

	/** What the jar's manifest says it is to the platform, or null. */
	private static String modType(SafeArchive archive) throws IOException {
		Attributes attributes = manifest(archive);
		return attributes == null ? null : attributes.getValue("FMLModType");
	}

	/** The jar's metadata, or null when it can't be used, which is then in {@link #refused} or {@link #unsupported()}. */
	private Candidate candidate(SafeArchive archive, String source, boolean nested) throws IOException {
		try {
			ModFile file = ModsTomlParser.parse(description(metadata(archive, platform)), jarVersion(archive));
			declared += file.mods().size();
			if (declared > MAX_MODS) throw new ArchiveException("it holds more than " + MAX_MODS + " mods");
			Candidate candidate = new Candidate(file, source, nested, outermost);
			String reason = unsupportedFile(archive);
			if (reason == null && file.mods().stream().anyMatch(mod -> mod.enumExtensions() != null)) reason = ADDS_ENUM_VALUES;
			if (reason == null) return candidate;
			unsupported.put(candidate, reason);
		} catch (MetadataException e) {
			refused.add(new Refused(source, e.getMessage(), List.of()));
		}
		return null;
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
		Attributes attributes = manifest(archive);
		return attributes == null ? null : attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
	}

	private static Attributes manifest(SafeArchive archive) throws IOException {
		if (!archive.contains(MANIFEST)) return null;
		try {
			return attributes(archive.readStart(MANIFEST, MAX_MANIFEST + 1));
		} catch (ArchiveException e) {
			throw e;
		} catch (IOException e) {
			return null; // a manifest nobody can read says nothing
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
				boolean described = inner.contains(platform.metadataPath());
				String kind = modType(inner);
				// What FML puts on its plugin layer, the only place it looks for mod languages.
				boolean brings = (LIBRARY.equals(kind) || kind == null && !described) && inner.contains(serviceFile(platform));
				// Even with a Fabric side: Fabric Loader doesn't look into a jar that is no Fabric mod.
				if (described && !brings) {
					self = candidate(inner, name, true);
					if (self == null) continue;
					mods.add(new ModJar(self, stored, TranslationCache.nestedSha(stored)));
				} else {
					String reason = unsupportedFile(inner);
					List<ModLanguages.Provided> provided = List.of();
					if (reason == null && brings) {
						try {
							provided = ModLanguages.read(inner, platform.languageService(), jarVersion(inner));
						} catch (ArchiveException e) {
							reason = e.getMessage();
						}
					}
					if (provided.isEmpty()) bundled.add(new NestedJars.Found<>(jar, name, outermost, new Library(stored, parent)));
					else offer(inner, provided, stored, name, new NestedJars.Found<>(jar, name, outermost, stored));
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

	/** The mod languages that are there, one of each name. */
	public List<Language> languages() {
		return choice().languages();
	}

	/** The versions of the platform's language loaders by name: its own and those the jars bring. */
	public Map<String, String> loaders() {
		Map<String, String> loaders = new HashMap<>(platform.loaders());
		languages().forEach(language -> loaders.put(language.name(), language.version()));
		return loaders;
	}

	/** What there is to say about languages and libraries that several jars bring. */
	public List<String> warnings() {
		return Stream.concat(choice().warnings().stream(), unmet.stream()).distinct().toList();
	}

	private ModLanguages.Choice choice() {
		return ModLanguages.choose(languages, platform.loaders().keySet());
	}

	/**
	 * The jars for the class path besides the mods': those of the languages, and the libraries these jars bundle, one copy
	 * of each.
	 *
	 * @param broken gets each jar whose copy of a library no other copy can stand in for, with the reason
	 */
	public List<Library> libraries(List<Candidate> loaded, Map<Candidate, String> broken) {
		Set<Candidate> alive = new HashSet<>(loaded);
		NestedJars.Selection<Library> selection = NestedJars.select(bundled.stream()
				.filter(found -> kept.contains(found.handle().path()) || alive.contains(found.handle().parent())).toList());
		selection.unmet().forEach(one -> {
			Candidate parent = one.request().handle().parent();
			if (alive.contains(parent)) broken.putIfAbsent(parent, one.reason());
			else unmet.add(one.reason()); // no mod to leave out for it
		});
		Set<Path> seen = new HashSet<>();
		Stream<Library> own = Stream.concat(languages().stream().map(Language::jar), carriers.stream()).map(path -> new Library(path, null));
		return Stream.concat(own, selection.chosen().stream().map(NestedJars.Found::handle)).filter(library -> seen.add(library.path())).toList();
	}
}
