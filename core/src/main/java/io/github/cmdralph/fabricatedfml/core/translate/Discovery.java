package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the platform's mods among jars, and what they bundle. Reads bytes only, each jar behind {@link SafeArchive}. */
public final class Discovery {
	/** Why a mod with enum extensions is left out. */
	public static final String ADDS_ENUM_VALUES = "it adds values to enums, which isn't supported yet";
	private static final String FABRIC_METADATA = "fabric.mod.json";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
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
	private final Fence fence;

	public Discovery(Platform platform, TranslationCache cache) {
		this(platform, cache, Fence.Limits.DEFAULT);
	}

	Discovery(Platform platform, TranslationCache cache, Fence.Limits limits) {
		this.platform = platform;
		this.cache = cache;
		this.fence = new Fence(limits);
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

	static String serviceFile(Platform platform) {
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

	static String metadata(SafeArchive archive, Platform platform) throws ArchiveException {
		return new String(archive.read(platform.metadataPath(), ModsTomlParser.MAX_LENGTH), StandardCharsets.UTF_8);
	}

	static String jarVersion(SafeArchive archive) throws IOException {
		Attributes attributes = manifest(archive);
		return attributes == null ? null : attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
	}

	static Attributes manifest(SafeArchive archive) throws IOException {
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
			refuse(jar.getFileName().toString(), e.getMessage(), null);
		}
	}

	/**
	 * Whatever in the jar takes too much time or memory costs only this jar.
	 *
	 * @param sha the hash the jar had before
	 */
	void add(Path jar, String sha) throws IOException {
		String name = jar.getFileName().toString();
		AtomicReference<JarScan> last = new AtomicReference<>();
		Fence.Outcome<JarScan> outcome = fence.run(List.of(name), () -> null, (nothing, part) -> {
			JarScan scan = new JarScan(platform, cache, name);
			last.set(scan);
			scan.look(jar, sha);
			return scan;
		}, JarScan::size).get(0);
		JarScan scan = outcome.value();
		if (scan == null) {
			refuse(name, outcome.problem(), last.get());
			return;
		}
		refused.addAll(scan.refused);
		unsupported.putAll(scan.unsupported);
		if (scan.problem != null) {
			refuse(name, scan.problem, scan);
			return;
		}
		mods.addAll(scan.mods);
		bundled.addAll(scan.bundled);
		languages.addAll(scan.languages);
		carriers.addAll(scan.carriers);
	}

	/** Without all of its parts none of them is used. */
	private void refuse(String name, String problem, JarScan scan) {
		List<Candidate> known = scan == null ? List.of() : scan.mods.stream().map(ModJar::candidate).toList();
		refused.add(new Refused(name, "the jar can't be used: " + problem, known));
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

	/** The mods that bundle a mod language, which is only there when they load. */
	Set<Candidate> offering() {
		return languages.stream().map(ModLanguages.Offer::parent).filter(Objects::nonNull).collect(Collectors.toSet());
	}

	/** The mod languages that are there beside these mods, one of each name: what mods that don't load bring doesn't count. */
	public List<Language> languages(Collection<Candidate> loaded) {
		return choice(loaded).languages();
	}

	/** The versions of the platform's language loaders by name beside these mods: its own and those the jars bring. */
	Map<String, String> loaders(Collection<Candidate> there) {
		Map<String, String> loaders = new HashMap<>(platform.loaders());
		languages(there).forEach(language -> loaders.put(language.name(), language.version()));
		return loaders;
	}

	/** Why a language that a jar brings isn't there beside these mods, by its name. */
	Map<String, String> missing(Collection<Candidate> there) {
		Set<Candidate> mods = Set.copyOf(there);
		Map<String, String> missing = new TreeMap<>(choice(there).missing());
		languages.stream().filter(offer -> offer.parent() != null && !mods.contains(offer.parent())).map(ModLanguages.Offer::language)
				.sorted(Comparator.comparing(Language::source))
				.forEach(language -> missing.putIfAbsent(language.name(), language.source() + " brings it, but only with a mod that isn't loaded"));
		return missing;
	}

	/** What there is to say about languages and libraries that several jars bring, beside these mods. */
	public List<String> warnings(Collection<Candidate> loaded) {
		// A copy that doesn't fit takes its mod out, which the mod is told; without one it is all there is to say.
		Stream<String> unmet = select(loaded).unmet().stream().filter(one -> one.request().handle().parent() == null).map(NestedJars.Unmet::reason);
		return Stream.concat(choice(loaded).warnings().stream(), unmet).distinct().toList();
	}

	private ModLanguages.Choice choice(Collection<Candidate> loaded) {
		Set<Candidate> mods = Set.copyOf(loaded);
		return ModLanguages.choose(languages.stream().filter(offer -> offer.parent() == null || mods.contains(offer.parent())).toList(),
				platform.loaders().keySet());
	}

	private NestedJars.Selection<Library> select(Collection<Candidate> loaded) {
		Set<Candidate> mods = Set.copyOf(loaded);
		return NestedJars.select(bundled.stream()
				.filter(found -> found.handle().parent() == null || mods.contains(found.handle().parent())).toList());
	}

	/**
	 * The jars for the class path besides the mods': those of the languages, and what is bundled beside them and by the mods,
	 * one copy of each library.
	 *
	 * @param broken gets each mod whose copy of a library no other copy can stand in for, with the reason
	 */
	public List<Library> libraries(List<Candidate> loaded, Map<Candidate, String> broken) {
		NestedJars.Selection<Library> selection = select(loaded);
		selection.unmet().forEach(one -> {
			Candidate parent = one.request().handle().parent();
			if (parent != null) broken.putIfAbsent(parent, one.reason());
		});
		Set<Path> seen = new HashSet<>();
		Stream<Library> own = Stream.concat(languages(loaded).stream().map(Language::jar), carriers.stream()).map(path -> new Library(path, null));
		return Stream.concat(own, selection.chosen().stream().map(NestedJars.Found::handle)).filter(library -> seen.add(library.path())).toList();
	}
}
