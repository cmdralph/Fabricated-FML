package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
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
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.ManifestCost;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumFile;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.metadata.VersionMemory;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;

/** Finds the platform's mods among jars, and what they bundle. Reads bytes only, each jar behind {@link SafeArchive}. */
public final class Discovery {
	private static final String FABRIC_METADATA = "fabric.mod.json";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
	/** About what is kept of one language jar. */
	private static final long FOUND = 1024;
	/** For the first section of a manifest: real ones' take 6 KB at most. */
	private static final int MAX_MANIFEST = 64 << 10;

	/** A jar that can't be used. {@code known} are those of its mods that were found before that turned out. */
	public record Refused(String file, String reason, List<Candidate> known) {
		public Refused {
			reason = Lines.clean(reason, 8000);
			known = List.copyOf(known);
		}
	}

	/**
	 * @param parent   the jar that bundles it; null for one that no mod does
	 * @param shadowed those of its mixin configs that aren't registered, as another file of their name comes before its own,
	 *                 as {@link LibraryCheck#shadowing} finds them
	 * @param mixes    whether the platform has Mixin read its manifest
	 */
	public record Library(Path path, Candidate parent, Set<String> shadowed, boolean mixes) {
		public Library {
			// In one order, as it goes into the cache's keys.
			shadowed = Collections.unmodifiableSet(new TreeSet<>(shadowed));
		}

		/** One of which no config is known to be shadowed. */
		public Library(Path path, Candidate parent, boolean mixes) {
			this(path, parent, Set.of(), mixes);
		}

		Library at(Path other) {
			return new Library(other, parent, shadowed, mixes);
		}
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

	/** As given, and once the jars are written again with what that told about the classes this side lacks. */
	private Platform platform;
	private final TranslationCache cache;
	private final boolean client;
	/** The names of the jars in the mods folder that a dedicated server does without, as they are for the client only. */
	private final List<String> leftOut = new ArrayList<>();
	private final List<ModJar> mods = new ArrayList<>();
	private final List<Refused> refused = new ArrayList<>();
	private final Map<Candidate, String> unsupported = new LinkedHashMap<>();
	private final VersionMemory versions = new VersionMemory();
	private final BundledLibraries bundled = new BundledLibraries(versions);
	private final List<ModLanguages.Offer> languages = new ArrayList<>();

	/** A jar in the mods folder, by its name there, and whether Mixin reads its manifest. */
	private record Carrier(String name, boolean mixes) {
	}

	/** The jars in the mods folder that are used without being a mod or a language, as copied into the cache. */
	private final Map<Path, Carrier> carriers = new LinkedHashMap<>();
	/** The language jars that can't be used, as a jar in the mods folder brings them, with the reason. */
	private final Map<Part, String> unlinkable = new HashMap<>();
	/** By language jar, what goes before it on the class path. */
	private final Map<Path, Path> overlays = new HashMap<>();
	private final Fence fence;
	private final Map<Candidate, List<EnumEntry>> enums = new HashMap<>();
	/** What there is to say about the copies of the jars that were written again. */
	private final List<String> renamed = new ArrayList<>();
	/** The jars that no candidate stands for and that the platform's lists hold all the same. */
	private final List<JarTree> files = new ArrayList<>();

	/** For a client. */
	public Discovery(Platform platform, TranslationCache cache) {
		this(platform, cache, true);
	}

	/** @param client false on a dedicated server, where a platform may leave out what is for the client only */
	public Discovery(Platform platform, TranslationCache cache, boolean client) {
		this(platform, cache, client, Fence.Limits.DEFAULT);
	}

	Discovery(Platform platform, TranslationCache cache, Fence.Limits limits) {
		this(platform, cache, true, limits);
	}

	private Discovery(Platform platform, TranslationCache cache, boolean client, Fence.Limits limits) {
		this.platform = platform;
		this.cache = cache;
		this.client = client;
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
		} catch (ArchiveException e) {
			return true; // to be refused with the reason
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
			ModFile file = platform.parseMetadata(metadata(archive, platform), platform.mainSection(archive), archive::isOnClassPath);
			for (ModFile.Mod mod : file.mods()) {
				versions.put(mod.id(), mod.version());
			}
			return versions;
		} catch (IOException | MetadataException e) {
			return Map.of();
		}
	}

	/** The text of the file a mod names for its constants, or null when the jar has none there. */
	static String enumFile(SafeArchive archive, ModFile.Mod mod) throws ArchiveException {
		String path = EnumFile.normalize(mod.enumExtensions());
		byte[] data = path == null ? null : archive.read(path, EnumFile.MAX_LENGTH);
		return data == null ? null : new String(data, StandardCharsets.UTF_8);
	}

	/** The constants of a jar whose files were taken before. */
	public static List<EnumEntry> enumEntries(SafeArchive archive, ModFile file, Consumer<String> problems) {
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
		if (length > MAX_MANIFEST) return null;
		if (ManifestCost.of(Arrays.copyOf(manifest, length)) > ManifestCost.MAX) {
			throw new ArchiveException("Its " + MANIFEST + " would cost Java too much time and memory");
		}
		return new Manifest(new ByteArrayInputStream(manifest, 0, length)).getMainAttributes();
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
		return cache.isStill(mod.found(), mod.sha256());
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
			JarScan scan = new JarScan(platform, cache, name, client);
			last.set(scan);
			scan.look(jar, sha);
			return scan;
		}, JarScan::size).get(0);
		JarScan scan = outcome.value();
		if (scan == null) {
			refuse(name, outcome.problem(), last.get());
			return;
		}
		if (scan.isLeftOut) {
			leftOut.add(name);
			return;
		}
		refused.addAll(scan.refused);
		unsupported.putAll(scan.unsupported);
		if (scan.library != null) files.add(scan.library);
		if (scan.problem != null) {
			refuse(name, scan.problem, scan);
			return;
		}
		mods.addAll(scan.mods);
		enums.putAll(scan.enums);
		bundled.add(scan.bundled);
		languages.addAll(scan.languages);
		scan.carriers.forEach(carrier -> carriers.putIfAbsent(carrier.path(), new Carrier(name, carrier.mixes())));
	}

	/**
	 * Adds a jar from the mods folder that Fabric Loader loads. One that is for the platform too is in the platform's lists,
	 * which place the other mods, so it is kept for {@link #files}. Takes from it what a jar of its own may take.
	 */
	public void addAlongside(Path jar) throws IOException {
		if (alsoFor(jar, platform).isEmpty()) return;
		String name = jar.getFileName().toString();
		String sha = cache.sha256(jar);
		JarTree tree = fence.run(List.of(name), () -> null, (nothing, part) -> new JarScan(platform, cache, name, client).alongside(jar, sha),
				found -> FOUND).get(0).value();
		if (tree != null) files.add(tree);
	}

	/** What the platform's lists hold besides the candidates: libraries in the mods folder, and what Fabric Loader loads. */
	public List<JarTree> files() {
		return List.copyOf(files);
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

	/**
	 * Writes every jar that was found again for the game that runs, and goes on with those copies. A jar that can't be written
	 * costs the jar in the mods folder that brings it. To be called once, after the last jar was added and before the mod
	 * languages are checked.
	 */
	public void rename(Renaming renaming) throws IOException {
		Map<Path, Renaming.Jar> jars = new LinkedHashMap<>();
		Map<Path, String> sources = new HashMap<>();
		for (ModJar mod : mods) {
			Set<String> configs = mod.file().mixins().stream().map(ModFile.MixinConfig::config).collect(Collectors.toSet());
			jars.put(mod.path(), new Renaming.Jar(mod.path(), mod.sha256(), configs, Set.copyOf(mod.file().accessTransformers())));
			sources.put(mod.path(), mod.candidate().source());
		}
		bundled.all().forEach(found -> sources.putIfAbsent(found.handle().path(), found.source()));
		languages.forEach(offer -> sources.putIfAbsent(offer.language().jar(), offer.language().source()));
		carriers.forEach((path, carrier) -> sources.putIfAbsent(path, carrier.name()));
		// What is no mod is kept under its hash, which is its name.
		sources.keySet().forEach(path -> jars.computeIfAbsent(path, jar -> new Renaming.Jar(jar, TranslationCache.nestedSha(jar), Set.of(), Set.of())));

		Map<Path, Renaming.Outcome> outcomes = renaming.write(List.copyOf(jars.values()), fence);
		refuseUnwritten(outcomes, sources);
		Set<String> leftOutClasses = new HashSet<>();
		outcomes.entrySet().stream().filter(one -> one.getValue().copy() != null)
				.sorted(Comparator.comparing(one -> sources.get(one.getKey()))).forEach(one -> {
					leftOutClasses.addAll(one.getValue().copy().leftOut());
					tell(sources.get(one.getKey()), one.getValue().copy());
				});
		Function<Path, Path> copy = path -> outcomes.get(path).copy().path();
		mods.replaceAll(mod -> new ModJar(mod.candidate(), copy.apply(mod.path()), mod.sha256(), mod.path()));
		UnaryOperator<NestedJars.Found<Library>> found = one -> new NestedJars.Found<>(one.jar(), one.source(), one.owner(),
				one.handle().at(copy.apply(one.handle().path())));
		bundled.replace(found);
		languages.replaceAll(offer -> {
			Language language = offer.language();
			return new ModLanguages.Offer(new Language(language.name(), language.version(), language.provider(), copy.apply(language.jar()),
					language.source(), language.packageVersion(), language.packages()), offer.bundled() == null ? null : found.apply(offer.bundled()));
		});
		Map<Path, Carrier> carried = new LinkedHashMap<>(carriers);
		carriers.clear();
		carried.forEach((path, carrier) -> carriers.putIfAbsent(copy.apply(path), carrier));
		platform = platform.withAbsent(renaming.clientClasses(), leftOutClasses);
	}

	/** Takes out all that a jar in the mods folder brings, where one of the jars it brings couldn't be written again. */
	private void refuseUnwritten(Map<Path, Renaming.Outcome> outcomes, Map<Path, String> sources) {
		// By the name of the jar in the mods folder, why.
		Map<String, String> broken = new TreeMap<>();
		Function<Path, String> problem = path -> outcomes.get(path).problem();
		BiConsumer<Path, String> note = (path, owner) -> {
			String why = problem.apply(path);
			if (why == null) return;
			String source = sources.get(path);
			broken.putIfAbsent(owner, source.equals(owner) ? why : JarScan.unusable(source, why));
		};
		mods.forEach(mod -> note.accept(mod.path(), mod.candidate().jar()));
		bundled.all().forEach(found -> note.accept(found.handle().path(), found.owner()));
		languages.forEach(offer -> note.accept(offer.language().jar(), offer.owner()));
		carriers.forEach((path, carrier) -> note.accept(path, carrier.name()));
		broken.forEach((owner, why) -> {
			List<Candidate> known = mods.stream().map(ModJar::candidate).filter(mod -> mod.jar().equals(owner)).toList();
			refused.add(new Refused(owner, "the jar can't be used: " + why, known));
		});
		mods.removeIf(mod -> broken.containsKey(mod.candidate().jar()));
		enums.keySet().removeIf(mod -> broken.containsKey(mod.jar()));
		bundled.removeIf(found -> broken.containsKey(found.owner()));
		languages.removeIf(offer -> broken.containsKey(offer.owner()));
		carriers.values().removeIf(carrier -> broken.containsKey(carrier.name()));
	}

	/** What the player is told of a copy in which not all is as it should be. */
	private void tell(String source, Renaming.Copy copy) {
		tell(source, copy.unrenamed(), " of its files can't be given the game's names and stay as they are, the first ");
		tell(source, copy.refused(), " of its classes can't be changed as " + platform.name() + " changes them and stay as they are, the first ");
		tell(source, copy.doubtful(), " of its files may name what isn't found when the game runs, the first ");
	}

	private void tell(String source, Map<String, String> entries, String what) {
		if (entries.isEmpty()) return;
		Map.Entry<String, String> first = new TreeMap<>(entries).firstEntry();
		renamed.add(Lines.clean(source + ": " + entries.size() + what + first.getKey() + ": " + first.getValue(), 2000));
	}

	/** The platform to go on with: after {@link #rename} it knows which classes this side lacks. */
	public Platform platform() {
		return platform;
	}

	/** A language jar as a jar in the mods folder brings it: {@code owner}, whose time it takes to check it. */
	private record Part(String owner, Path jar) {
		static Part of(ModLanguages.Offer offer) {
			return new Part(offer.owner(), offer.language().jar());
		}
	}

	/** What became of one language jar; {@code problem} is null when its languages can be used. */
	private record Looked(LanguageOverlay overlay, String problem) {
		long size() {
			return FOUND + (overlay == null ? 0 : overlay.size());
		}
	}

	/**
	 * Leaves out the mod languages of each jar in which a class that is one can't be loaded or linked, and makes the overlays
	 * of the others. Each jar in the mods folder has one time limit for all the language jars it brings, and one that takes
	 * too much costs only its languages.
	 *
	 * @param world what a jar's classes are checked against, with these jars on the class path
	 * @param build what tells one build of Fabricated-FML from another
	 */
	public void checkLanguages(Function<List<Path>, World> world, boolean client, String build) throws IOException {
		List<Part> parts = languages.stream().map(Part::of).distinct().sorted(Comparator.comparing(Part::jar).thenComparing(Part::owner)).toList();
		List<Fence.Outcome<Looked>> outcomes = fence.run(parts.stream().map(Part::owner).toList(), () -> null,
				(nothing, part) -> look(parts.get(part).jar(), world, client, build), Looked::size);
		for (int i = 0; i < parts.size(); i++) {
			Looked looked = outcomes.get(i).value();
			String problem = looked == null ? outcomes.get(i).problem() : looked.problem();
			if (problem != null) {
				unlinkable.put(parts.get(i), problem);
				continue;
			}
			Path overlay = looked.overlay().keep(cache);
			if (overlay != null) overlays.put(parts.get(i).jar(), overlay);
		}
		bundled.removeIf(copy -> unlinkable.containsKey(new Part(copy.owner(), copy.handle().path())));
	}

	private Looked look(Path jar, Function<List<Path>, World> world, boolean client, String build) {
		try {
			LanguageCheck check = new LanguageCheck(platform, client, world.apply(classPath(jar)));
			for (ModLanguages.Offer offer : languages) {
				String problem = offer.language().jar().equals(jar) ? check.problem(offer.language().provider()) : null;
				if (problem != null) return new Looked(null, problem);
			}
			return new Looked(LanguageOverlay.of(jar, platform, cache, build), null);
		} catch (IOException e) {
			return new Looked(null, e.getMessage());
		}
	}

	/**
	 * A language's jar and all that may be on the class path with it, the jar first. Other mods and what only they bundle don't
	 * count: which of them load isn't known yet.
	 */
	private List<Path> classPath(Path jar) {
		Set<Candidate> parents = languages.stream().filter(offer -> offer.language().jar().equals(jar)).map(ModLanguages.Offer::parent)
				.filter(Objects::nonNull).collect(Collectors.toSet());
		Predicate<Candidate> beside = parent -> parent == null || parents.contains(parent);
		return Stream.of(Stream.of(jar),
				languages.stream().filter(offer -> beside.test(offer.parent())).map(offer -> offer.language().jar()),
				carriers.keySet().stream(),
				bundled.all().filter(found -> beside.test(found.handle().parent())).map(found -> found.handle().path())).flatMap(Function.identity()).distinct().toList();
	}

	/** What goes before a language's jar on the class path, as {@link #checkLanguages} made it; null when nothing does. */
	public Path overlay(Path jar) {
		return overlays.get(jar);
	}

	/** The mods that bundle a copy of a library of which some copy brings a mod language: which are there depends on them. */
	Set<Candidate> offering() {
		return bundled.bringing(librariesWithLanguages());
	}

	private Set<String> librariesWithLanguages() {
		return languages.stream().map(ModLanguages.Offer::bundled).filter(Objects::nonNull).map(copy -> copy.jar().library()).collect(Collectors.toSet());
	}

	/** The mod languages that are there beside these mods, one of each name: what mods that don't load bring doesn't count. */
	public List<Language> languages(Collection<Candidate> loaded) {
		return choice(loaded, copies(loaded)).languages();
	}

	/**
	 * The language loaders by name.
	 *
	 * @param versions of those that are there: the platform's own and those the jars bring
	 * @param missing why any other that a jar brings isn't there
	 */
	record Loaders(Map<String, String> versions, Map<String, String> missing) {
	}

	/** The language loaders beside these mods. They are asked for with very many choices of mods, so the copies are looked through once. */
	Loaders loaders(Collection<Candidate> there) {
		Set<Path> copies = copies(there);
		ModLanguages.Choice choice = choice(there, copies);
		Map<String, String> versions = new HashMap<>(platform.loaders());
		choice.languages().forEach(language -> versions.put(language.name(), language.version()));
		Set<Candidate> mods = Set.copyOf(there);
		Map<String, String> missing = new TreeMap<>(choice.missing());
		languages.stream().sorted(Comparator.comparing(offer -> offer.language().source())).forEach(offer -> {
			String problem = unlinkable.get(Part.of(offer));
			String why = problem != null ? "it can't be used: " + problem
					: offer.parent() != null && !mods.contains(offer.parent()) ? "only with a mod that isn't loaded"
					: offer.bundled() != null && !copies.contains(offer.language().jar()) ? "another copy of its library is used" : null;
			if (why != null) missing.putIfAbsent(offer.language().name(), offer.language().source() + " brings it, but " + why);
		});
		return new Loaders(versions, missing);
	}

	/** What there is to say about jars left out, and about languages and libraries that several jars bring, beside these mods. */
	public List<String> warnings(Collection<Candidate> loaded) {
		Stream<String> unused = offered(loaded).filter(offer -> unlinkable.containsKey(Part.of(offer)))
				.map(offer -> "The mod language " + offer.language().name() + " " + offer.language().version() + " from " + offer.language().source()
						+ " can't be used: " + unlinkable.get(Part.of(offer)))
				.sorted();
		// A copy that doesn't fit takes its mod out, which the mod is told; without one it is all there is to say.
		Stream<String> unmet = bundled.choose(Set.copyOf(loaded)).unmet().stream().filter(one -> one.request().handle().parent() == null).map(NestedJars.Unmet::reason);
		Stream<String> absent = leftOut.stream().sorted()
				.map(name -> name + " isn't loaded: it says it is for the client only, and this is a dedicated server");
		return Stream.of(absent, renamed.stream(), unused, choice(loaded, copies(loaded)).warnings().stream(), unmet).flatMap(Function.identity())
				.distinct().toList();
	}

	/** The languages that are offered beside these mods. */
	private Stream<ModLanguages.Offer> offered(Collection<Candidate> loaded) {
		Set<Candidate> mods = Set.copyOf(loaded);
		return languages.stream().filter(offer -> offer.parent() == null || mods.contains(offer.parent()));
	}

	private ModLanguages.Choice choice(Collection<Candidate> loaded, Set<Path> copies) {
		return ModLanguages.choose(offered(loaded).filter(offer -> !unlinkable.containsKey(Part.of(offer)))
				.filter(offer -> offer.bundled() == null || copies.contains(offer.language().jar())).toList(), platform.loaders().keySet(), versions);
	}

	/** The jars that are used beside these mods, of the bundled libraries of which some copy brings a language. */
	private Set<Path> copies(Collection<Candidate> loaded) {
		return bundled.choose(Set.copyOf(loaded), librariesWithLanguages()).chosen().stream().map(found -> found.handle().path()).collect(Collectors.toSet());
	}

	/**
	 * Where a jar for the class path that no mod answers for comes from.
	 *
	 * @param jar    the name of the jar in the mods folder that brings it
	 * @param source what the player sees of where it is
	 */
	public record Origin(String jar, String source) {
	}

	/**
	 * Of a library as {@link #libraries} lists them beside these mods. The first jar that brings it counts, of those that are
	 * there: a mod that isn't loaded brings nothing. One that is there whatever loads goes before a mod's.
	 */
	public Origin origin(Path library, Collection<Candidate> loaded) {
		return Stream.of(Stream.ofNullable(carriers.get(library)).map(carrier -> new Origin(carrier.name(), carrier.name())),
				offered(loaded).filter(offer -> offer.language().jar().equals(library))
						.map(offer -> new Origin(offer.owner(), offer.language().source())),
				bundled.all().filter(found -> found.handle().path().equals(library))
						.filter(found -> found.handle().parent() == null || loaded.contains(found.handle().parent()))
						.sorted(Comparator.comparing(found -> found.handle().parent() != null))
						.map(found -> new Origin(found.owner(), found.source())))
				.flatMap(Function.identity()).findFirst().orElseThrow();
	}

	/**
	 * The jars for the class path besides the mods': those of the languages, and what is bundled beside them and by the mods,
	 * one copy of each library. A copy whose language isn't used is still the library that mods bring; it comes after the
	 * languages that are, whose classes are the ones that run.
	 *
	 * @param broken gets each mod whose copy of a library no other copy can stand in for, with the reason
	 */
	public List<Library> libraries(List<Candidate> loaded, Map<Candidate, String> broken) {
		NestedJars.Selection<Library> selection = bundled.choose(Set.copyOf(loaded));
		selection.unmet().forEach(one -> {
			Candidate parent = one.request().handle().parent();
			if (parent != null) broken.putIfAbsent(parent, one.reason());
		});
		Set<Path> seen = new HashSet<>();
		// Only a plugin can be a language.
		boolean mixes = platform.dialect().mixesFrom("LIBRARY");
		Stream<Library> own = Stream.concat(languages(loaded).stream().map(language -> new Library(language.jar(), null, mixes)),
				carriers.entrySet().stream().map(carrier -> new Library(carrier.getKey(), null, carrier.getValue().mixes())));
		return Stream.concat(own, selection.chosen().stream().map(NestedJars.Found::handle)).filter(library -> seen.add(library.path())).toList();
	}
}
