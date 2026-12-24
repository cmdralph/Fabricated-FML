package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.bridge.LoaderBridge.Addition;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.CacheException;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.patch.FabricEffects;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.patch.HookClashes;
import io.github.cmdralph.fabricatedfml.core.patch.PatchedGame;
import io.github.cmdralph.fabricatedfml.core.patch.RequiredHooks;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.report.Report;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods;
import io.github.cmdralph.fabricatedfml.core.translate.JarTrees;
import io.github.cmdralph.fabricatedfml.core.translate.KeyParts;
import io.github.cmdralph.fabricatedfml.core.translate.LibraryCheck;
import io.github.cmdralph.fabricatedfml.core.translate.MixinConfigs;
import io.github.cmdralph.fabricatedfml.core.translate.ModJar;
import io.github.cmdralph.fabricatedfml.core.translate.OpenJars;
import io.github.cmdralph.fabricatedfml.core.translate.Platform;
import io.github.cmdralph.fabricatedfml.core.translate.Renaming;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;
import io.github.cmdralph.fabricatedfml.core.translate.Settling;
import io.github.cmdralph.fabricatedfml.core.translate.Settling.Outcome;
import io.github.cmdralph.fabricatedfml.core.translate.Translator;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;
import io.github.cmdralph.fabricatedfml.core.translate.Verdict;
import io.github.cmdralph.fabricatedfml.core.translate.World;
import io.github.cmdralph.fabricatedfml.core.world.InstalledNow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Finds the platform's mods, translates and checks them, and hands those that can work to Fabric Loader. */
final class Launch {
	static final String MOD_ID = "fabricated-fml";
	private static final String FILES = "fabricated-fml/";
	private static final String RUNTIME = "META-INF/fabricated-fml/runtime.jar";
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated-FML");

	private final LoaderBridge loader;
	private final Report report = new Report();
	private Platform platform;
	private TranslationCache cache;
	private Discovery discovery;
	private Seams seams;
	private Path runtime;
	private EnumTable enums;
	/** What tells this build of Fabricated-FML from another. */
	private String build;
	private Environment environment;
	private KeyParts keyParts;
	/** What tells this game from another: its jars and what Fabric Loader patched in it. */
	private List<String> gameKey;
	List<Installed> fabric;
	/** The mixin configs of the runtime library and of every seam. */
	private List<String> ourConfigs;
	private Translator translator;
	private LibraryCheck libraryCheck;
	// By jar: a mod is looked at again when another turns out broken.
	private final Set<String> translated = new HashSet<>();
	private final Set<String> reused = new HashSet<>();

	Launch(LoaderBridge loader) {
		this.loader = loader;
	}

	/** Everything is found out before anything is handed to Fabric Loader, so that it can be done again. */
	static void start(Supplier<LoaderBridge> loader) throws IOException, JsonException, ReflectiveOperationException {
		long start = System.nanoTime();
		if (!new Launch(loader.get()).run(start, true)) new Launch(loader.get()).run(start, false);
	}

	/**
	 * @param start    when the first try began
	 * @param mayTrust whether the cache may be trusted, if the last launch was like this one and went well
	 * @return false if it was trusted and can't be: all is to be done again without
	 */
	private boolean run(long start, boolean mayTrust) throws IOException, JsonException, ReflectiveOperationException {
		platform = Platform.parse(text("platform.json"));
		List<Path> jars = candidates();
		Path settings = loader.configDir().resolve(Config.FILE_NAME);
		if (jars.isEmpty()) {
			WorldGuard.set(new WorldGuard(InstalledNow.of(List.of(), List.of(), List.of()), () -> others(loader.installed()).keySet(), settings));
			return true;
		}

		Config.Loaded config = Config.load(settings);
		config.warnings().forEach(report::warning);
		cache = new TranslationCache(loader.gameDir(), true, true);
		Outcome outcome;
		Given given;
		try {
			begin(config.config());
			if (cache.trust(kind(settings), mayTrust)) LOGGER.info("All is as at the last launch, so the cache is not read for damage");
			runtime = runtime(cache, loader.file(MOD_ID, RUNTIME), build);
			discover(jars);
			try (Workplace place = new Workplace(loader, runtime, ClassShapes.parse(text("shapes.json")), InstalledMods.tweaks(fabric),
					this::fabricEffects)) {
				outcome = settle(place, config.config().disabledMods());
				given = given(place, outcome, config.config().allHooks());
			}
			write(outcome);
			cache.endsWith((given == null ? "" : given.text()) + report.render());
		} catch (Throwable e) {
			if (!cache.isTrusting()) throw e;
			LOGGER.info("Reading the whole cache, as this launch isn't like the last one: {}", Lines.clean(String.valueOf(e), 1000));
			cache.abandon();
			return false;
		}
		outcome.resolution().disabled().forEach(rejection -> notLoading(rejection.candidate().source(), rejection.reason()));
		discovery.refused().forEach(refused -> notLoading(refused.file(), refused.reason()));
		if (given != null) handOver(given);
		LateFailures.watch(report.translations(translated.size(), reused.size()), loader.gameDir());
		WorldGuard.set(new WorldGuard(InstalledNow.of(outcome.resolution().loaded(), outcome.resolution().disabled(), discovery.refused()),
				environment.fabric()::keySet, settings));
		cache.finish(config.config().cacheUnusedLaunches());
		GameWorked.then(cache.worked());
		LOGGER.info("{} of {} {} mods loaded in {} ms ({} translated, {} from the cache). Details: {}", outcome.mods().size(),
				outcome.mods().size() + outcome.resolution().disabled().size() + discovery.refused().size(), platform.name(),
				(System.nanoTime() - start) / 1_000_000, translated.size(), reused.size(), Report.PATH);
		return true;
	}

	/** Reads what there is besides the mods. Nothing of the cache's is used for that. */
	private void begin(Config config) throws IOException, JsonException, ReflectiveOperationException {
		build = cache.sha256(loader.jar(MOD_ID));
		Map<String, String> installed = loader.installed();
		seams = Seams.deferred(text("seams.json"), this::generatedSeams);
		keyParts = new KeyParts(build, installed.get("minecraft"), installed.get("fabricloader"), installed.get("fabric-api"), platform.version(),
				cache.sha256(loader.mixinJar()), librariesHash(), Runtime.version().feature(), loader.isClient(), config.fingerprint());
		enums = EnumTable.parse(text("enums.json"));
		fabric = loader.mods();
		gameKey = gameKey();
	}

	/** What tells this launch from others: all that is installed, the game and the settings. */
	private String kind(Path settings) throws IOException {
		List<String> parts = new ArrayList<>(List.of(keyParts.text(), loader.installed().toString()));
		parts.addAll(gameKey);
		parts.add(Files.exists(settings) ? hash(settings) : "");
		for (Path jar : jars()) parts.add(jar.getFileName() + " " + hash(jar));
		for (Path jar : new TreeSet<>(loader.jars())) parts.add(hash(jar));
		return Json.write(parts, false);
	}

	/** Of a file, or something new each time where that can't tell whether it changed. */
	private String hash(Path file) {
		try {
			if (!Files.isDirectory(file)) return cache.sha256(file);
		} catch (IOException e) {
			// Whoever needs the file says so.
		}
		return file + " " + System.nanoTime();
	}

	private void discover(List<Path> jars) throws IOException, JsonException, ReflectiveOperationException {
		discovery = new Discovery(platform, cache, loader.isClient());
		jars.forEach(discovery::add);
		for (Path jar : loadedByFabric()) discovery.addAlongside(jar);
		// Mods that don't have the game's names are written again, and all that follows works on those copies.
		if (!platform.names().isEmpty()) {
			discovery.rename(new Renaming(cache, text(platform.names()), build, loader.isClient(), Workplace.unpatched(loader), List.of(runtime)));
			platform = discovery.platform();
		}
		environment = new Environment(loader.isClient(), Map.of(LaunchState.GAME, platform.minecraft(), platform.id(), platform.version()),
				others(loader.installed()), platform.loaders()).askedBy(discovery.mods().stream().map(ModJar::file).toList())
				.withFiles(discovery.files(), JarTrees.platform(platform.id(), text("bundled.json")))
				.under(platform.rules());
	}

	private Outcome settle(Workplace place, List<String> disabled) throws IOException, JsonException, ReflectiveOperationException {
		// Another set of methods that stay the game's, or that Fabric mods bring, is another game to check against.
		KeyParts forGame = keyParts.withGame(Hashing.sha256(String.join("\n", gameKey) + new TreeMap<>(place.kept()) + new TreeMap<>(place.brought())));
		translator = new Translator(platform, seams, enums, ChangedCalls.parse(text("calls.json")), cache, forGame);
		libraryCheck = new LibraryCheck(platform, seams, cache, forGame);
		discovery.checkLanguages(classPath -> place.with(place.open(classPath)), loader.isClient(), build);
		ourConfigs = ourConfigs();
		Settling settling = new Settling(discovery, platform, environment, loader.mixinConfigs(), ourConfigs, enums);
		Outcome outcome = settling.settle(disabled, (mods, checked, libraries, ids) -> translate(place, mods, checked, libraries, ids));
		keptForFabric(place.clashes());
		Optional<String> refusal = RequiredHooks.parse(text("platform.json")).refusal(place.clashes(), platform.name());
		if (refusal.isPresent()) throw new IllegalStateException(refusal.get());
		return outcome;
	}

	private String librariesHash() throws IOException, ReflectiveOperationException {
		StringBuilder hashes = new StringBuilder();
		for (Path jar : loader.libraryJars()) hashes.append(cache.sha256(jar)).append('\n');
		return Hashing.sha256(hashes.toString());
	}

	private String text(String file) throws IOException {
		return Files.readString(loader.file(MOD_ID, FILES + file));
	}

	/** Read only where a mod is checked or the game's classes are made: most launches do neither. */
	private String generatedSeams() {
		try {
			return text("hooks.json");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private List<Path> candidates() throws IOException {
		return jars().stream().filter(file -> Discovery.isCandidate(file, platform)).toList();
	}

	/** The jars in the mods folder that Fabric Loader looks at too. */
	private List<Path> jars() throws IOException {
		if (!Files.isDirectory(loader.modsDir())) return List.of();
		List<Path> jars = new ArrayList<>();
		try (Stream<Path> files = Files.list(loader.modsDir())) {
			for (Path file : files.sorted().toList()) {
				String name = file.getFileName().toString();
				if (name.endsWith(".jar") && !name.startsWith(".") && Files.isRegularFile(file) && !Files.isHidden(file)) jars.add(file);
			}
		}
		return jars;
	}

	/** The runtime library, taken out of our own jar only when a mod needs it. */
	static Path runtime(TranslationCache cache, Path ours, String build) throws IOException {
		Path known = cache.nested(build, RUNTIME).orElse(null);
		// The index may be lost while the library is there, and there may be no room for another copy of it.
		if (known == null) known = cache.storedNested(Hashing.sha256(ours), build, RUNTIME).orElse(null);
		return known != null ? known : cache.storeNested(out -> Files.copy(ours, out), build, RUNTIME);
	}

	/** Fabric's mods, without the parts of the game and of ourselves. */
	private Map<String, String> others(Map<String, String> installed) throws IOException {
		Map<String, String> others = new HashMap<>(installed);
		others.keySet().removeAll(Set.of("minecraft", "java", "fabricloader", MOD_ID));
		// A jar for both platforms may go by another id on each.
		for (Path jar : loadedByFabric()) Discovery.alsoFor(jar, platform).forEach(others::putIfAbsent);
		return others;
	}

	/** The jars in the mods folder that are Fabric mods. */
	private List<Path> loadedByFabric() throws IOException {
		Set<Path> loaded = loader.jars();
		List<Path> jars = new ArrayList<>();
		for (Path jar : jars()) {
			if (loaded.contains(jar.toRealPath())) jars.add(jar);
		}
		return jars;
	}

	/** The runtime library's and every seam's. */
	private List<String> ourConfigs() throws IOException, JsonException {
		List<String> configs = new ArrayList<>();
		for (Object config : (List<?>) Json.parseObject(text("runtime.json")).get("mixins")) configs.add(String.valueOf(config));
		configs.addAll(seams.configs());
		return configs;
	}

	private List<Translated> translate(Workplace place, List<ModJar> mods, List<ModJar> checked, List<Library> found, Set<String> ids)
			throws IOException, JsonException {
		List<Candidate> loaded = mods.stream().map(ModJar::candidate).toList();
		List<Path> libraryJars = LanguageWiring.classPath(discovery.languages(loaded), discovery::overlay, found);
		OpenJars jars = place.open(ClassPath.jars(mods.stream().map(mod -> new ClassPath.Mod(null, mod.path(), List.of())).toList(), libraryJars));
		World world = place.with(jars);
		List<Library> libraries = LibraryCheck.shadowing(found, jars, taken(mods, ids), name -> modFile(name, mods, jars));
		// What the libraries that no mod brings add to classes is there for the mods too.
		World added = world.adding(check(libraries, loaded, jars, world).stream().map(LibraryCheck.Checked::additions).toList());
		List<Translated> result = translator.translate(mods, checked, libraries, jars, added, ids);
		for (Translated one : result) {
			if (!one.fromCache()) translated.add(one.mod().sha256());
			else if (!translated.contains(one.mod().sha256())) reused.add(one.mod().sha256());
		}
		return result;
	}

	private List<LibraryCheck.Checked> check(List<Library> libraries, List<Candidate> loaded, OpenJars jars, World world) throws IOException {
		return libraryCheck.check(libraries, library -> discovery.origin(library, loaded).jar(), jars, world);
	}

	/** What the Fabric mods do to the game, looked at again only when one of the mods changes. */
	private FabricEffects fabricEffects(GamePatches patches, ClassBytesSource game, ClassBytesSource others)
			throws IOException, ReflectiveOperationException {
		List<String> parts = new ArrayList<>(List.of(keyParts.text(), loader.installed().toString()));
		parts.addAll(gameKey);
		boolean packed = true;
		for (Path jar : new TreeSet<>(loader.jars())) {
			// A folder, as in a development environment, may change at any time.
			if (Files.isDirectory(jar)) packed = false;
			else parts.add(cache.sha256(jar));
		}
		String name = packed ? TranslationCache.entryName("fabric-mods", Hashing.sha256(String.join("\n", parts))) : null;
		return keptWhereItCanBe(name, kept -> FabricEffects.of(cache, kept, fabric, game, others, patches, loader.isClient(), loader::checkReads),
				this::warn);
	}

	/** Works something out and keeps it in the cache under {@code name}, or nowhere when that is null. */
	interface Work<T> {
		T keptAs(String name) throws IOException, ReflectiveOperationException;
	}

	/**
	 * The ids of the packs of the mods and of the platform's own, each of which replaces the resources of those before it. The
	 * platform's goes where it stands among the mods.
	 *
	 * @param mods  the packs of each mod, in load order
	 * @param below the mods that load before the platform
	 */
	static <T> List<String> packs(Map<T, List<String>> mods, Set<T> below, String platform) {
		List<String> packs = new ArrayList<>();
		int at = 0;
		for (Map.Entry<T, List<String>> mod : mods.entrySet()) {
			packs.addAll(mod.getValue());
			if (below.contains(mod.getKey())) at = packs.size();
		}
		packs.add(at, platform);
		return packs;
	}

	/**
	 * For a record that only saves the work next time, and that the game loads nothing from: where it can't be written, the
	 * work is done once more without it, and the launch goes on.
	 */
	static <T> T keptWhereItCanBe(String name, Work<T> work, Consumer<String> warn) throws IOException, ReflectiveOperationException {
		try {
			return work.keptAs(name);
		} catch (CacheException e) {
			warn.accept("The cache can't be written, so what Fabric mods do to the game is worked out again at each launch: " + e.getCause());
			return work.keptAs(null);
		}
	}

	/** To be asked before the game's classes are replaced, which changes what Loader's map holds. */
	private List<String> gameKey() throws IOException, ReflectiveOperationException {
		List<String> key = new ArrayList<>();
		for (Path jar : loader.gameJars()) key.add(Files.isDirectory(jar) ? jar.toString() + System.nanoTime() : cache.sha256(jar));
		new TreeMap<>(loader.patchedByLoader()).forEach((name, data) -> key.add(name + " " + Hashing.sha256(data)));
		return key;
	}

	/** Says which Fabric mods keep changes of the platform's out of the game, and which. */
	private void keptForFabric(List<HookClashes.Clash> clashes) {
		Map<String, Set<String>> mods = new TreeMap<>();
		for (HookClashes.Clash clash : clashes) {
			mods.computeIfAbsent(clash.mod(), mod -> new TreeSet<>()).add(clash.type().replace('/', '.') + "." + clash.method());
		}
		mods.forEach((mod, methods) -> {
			report.warning("The Fabric mod " + mod + " changes the game where " + platform.name() + " does: " + methods.size()
					+ " of " + platform.name() + "'s changes are left out, so parts of " + platform.name() + " mods may not work");
			LOGGER.info("Left as the game has them for the Fabric mod {}: {}", Lines.clean(mod, 100), Lines.clean(String.join(", ", methods), 20_000));
		});
	}

	/** All that a launch gives the game. */
	private record Given(List<Addition> additions, LaunchState state, List<Discovery.Language> languages, PatchedGame game) {
		/** The same for two launches that give the game the same. */
		private String text() {
			return Stream.concat(additions.stream(), Stream.of(state.runtime(), state.mods(), new TreeMap<>(state.standIns()), new TreeMap<>(state.fabricMods()),
					state.packs(), state.languages(), state.enumPlan(), game.jar())).map(String::valueOf).collect(Collectors.joining("\n"));
		}
	}

	/** Null where no mod is left. */
	private Given given(Workplace place, Outcome outcome, boolean allHooks) throws IOException, JsonException {
		if (outcome.mods().isEmpty()) return null;
		Set<String> triggers = new TreeSet<>(allHooks ? seams.triggers() : Set.of());
		outcome.mods().forEach(mod -> triggers.addAll(mod.verdict().triggers()));
		List<Discovery.Language> chosen = discovery.languages(outcome.resolution().loaded());
		LanguageWiring languages = LanguageWiring.of(chosen, discovery::overlay, outcome.libraries());
		List<ClassPath.Mod> mods = new ArrayList<>();
		Map<Candidate, List<String>> modPacks = new LinkedHashMap<>();
		Collection<Candidate> replaced = outcome.resolution().replaced().keySet();
		for (Translated mod : outcome.mods()) {
			List<String> texts;
			try {
				texts = FabricMetadata.write(mod.mod().file(), platform, mod.tweaker(), outcome.ids());
			} catch (MetadataException e) {
				throw new IllegalStateException("Metadata that was fine before isn't now", e);
			}
			mods.add(new ClassPath.Mod(mod.overlay(), mod.mod().path(), texts));
			List<String> ids = new ArrayList<>();
			for (String text : texts) ids.add((String) Json.parseObject(text).get("id"));
			modPacks.put(mod.mod().candidate(), ids);
		}
		OpenJars opened = place.open(ClassPath.jars(mods, languages.classPath()));
		List<ModJar> loading = outcome.mods().stream().map(Translated::mod).toList();
		Set<String> taken = taken(loading, outcome.ids());
		Function<String, byte[]> modFiles = name -> modFile(name, loading, opened);
		List<Library> marked = LibraryCheck.shadowing(outcome.libraries(), opened, taken, modFiles);
		List<LibraryCheck.Checked> checked = check(marked, outcome.resolution().loaded(), opened, place.with(opened));
		for (LibraryCheck.Checked library : checked) {
			triggers.addAll(library.triggers());
			tell(library, outcome.resolution().loaded());
		}
		Map<String, Object> metadata = new LinkedHashMap<>(Json.parseObject(text("runtime.json")));
		List<Object> configs = new ArrayList<>((List<?>) metadata.get("mixins"));
		configs.addAll(seams.configs(triggers));
		metadata.put("mixins", configs);
		List<String> packs = packs(modPacks, Set.copyOf(Resolver.before(platform.id(), outcome.resolution().loaded(), environment, replaced)),
				(String) metadata.get("id"));

		List<EnumEntry> constants = outcome.mods().stream().flatMap(mod -> discovery.enumEntries(mod.mod().candidate()).stream()).toList();
		RuntimeLibrary library = RuntimeLibrary.of(runtime, constants, cache);
		Map<String, Object> holder = new LinkedHashMap<>(Map.of("schemaVersion", 1));
		holder.put("id", MOD_ID + "-libraries");
		holder.put("version", platform.version());
		holder.put("name", "Libraries of " + platform.name() + " mods");
		holder.put("depends", Map.of("fabricloader", ">=" + platform.loaderFor(platform.defaultMixin())));
		holder.put("mixins", libraryMixins(LibraryCheck.registered(marked, checked, opened, taken, modFiles), outcome.resolution().loaded()));
		List<Addition> additions = ClassPath.additions(new Addition(Json.write(metadata, true), library.jars()), mods, Json.write(holder, true),
				languages.classPath());
		Map<Candidate, Path> originals = new HashMap<>();
		loading.forEach(mod -> originals.put(mod.candidate(), mod.path()));
		Map<String, Path> found = new LinkedHashMap<>();
		Map<String, Map<String, String>> standIns = new HashMap<>();
		Map<String, String> others = new TreeMap<>(environment.fabricMods());
		for (Resolver.Place file : Resolver.found(originals.keySet(), environment, replaced)) {
			if (file.jar() != null || environment.provided().containsKey(file.id())) {
				found.put(file.id(), originals.get(file.jar()));
				continue;
			}
			// A Fabric mod that is one of the platform's too: in the list it stands where that one does.
			Map<String, String> ids = new TreeMap<>();
			for (ModFile.Mod mod : file.mods()) {
				String version = others.remove(mod.id());
				if (version != null) ids.put(mod.id(), version);
			}
			if (ids.isEmpty()) continue;
			found.put(file.id(), null);
			standIns.put(file.id(), ids);
		}
		LaunchState state = new LaunchState(loader.isClient(), loader.gameDir(), platform.minecraft(), platform.version(), runtime,
				found, standIns, others, packs, languages.languages(), library.enumPlan());
		return new Given(additions, state, chosen, patchedGame(place, triggers));
	}

	private void handOver(Given given) throws IOException, ReflectiveOperationException {
		LanguageWiring.define(given.languages(), loader::definePackages);
		LaunchState.set(given.state());
		loader.add(given.additions());
		loader.replaceGameClasses(given.game().jar());
	}

	/** The names that no library's mixin config is registered under: those of Fabric's mods, of our own and of these mods. */
	private Set<String> taken(List<ModJar> mods, Set<String> ids) {
		Set<String> names = new HashSet<>(loader.mixinConfigs().keySet());
		names.addAll(ourConfigs);
		for (ModJar mod : mods) {
			MixinConfigs.applied(mod.file(), ids).forEach(config -> names.add(config.config()));
		}
		return names;
	}

	/** The mixin configs that libraries bring. The platform passes over a name that is there already, and Fabric Loader stops at it. */
	private List<String> libraryMixins(LibraryCheck.Registration registration, List<Candidate> loaded) {
		registration.shadowed().forEach((library, some) -> warn(LibraryCheck.Registration.warning(discovery.origin(library, loaded).source(), some)));
		return registration.configs();
	}

	/** The file of a name that a mod has, which the class path finds before any library's; null when no mod has one. */
	byte[] modFile(String name, List<ModJar> mods, OpenJars jars) {
		for (Installed mod : fabric) {
			byte[] data = mod.onClassPath().apply(name);
			if (data != null) return data;
		}
		return jars.file(name, mods.stream().map(ModJar::path).toList());
	}

	private void tell(LibraryCheck.Checked library, List<Candidate> loaded) {
		library.warnings(discovery.origin(library.path(), loaded).source(), platform.name()).forEach(this::warn);
	}

	private void warn(String warning) {
		LOGGER.warn("{}", Lines.clean(warning, 2000));
		report.warning(warning);
	}

	private PatchedGame patchedGame(Workplace place, Set<String> triggers) throws IOException {
		List<String> key = new ArrayList<>(List.of(build, loader.installed().get("fabricloader"), String.valueOf(loader.isClient())));
		key.addAll(gameKey);
		PatchedGame game = place.patchedGame(cache, key, seams, triggers);
		game.errors().forEach(error -> {
			LOGGER.error("{}", error);
			report.warning(error);
		});
		game.warnings().forEach(report::warning);
		return game;
	}

	/** Everything into the report but what the cache saved. */
	private void write(Outcome outcome) {
		Map<String, String> installed = loader.installed();
		report.header("Minecraft", platform.minecraft() + (loader.isClient() ? " client" : " server")).header("Fabricated-FML", installed.get(MOD_ID))
				.header(platform.name(), platform.version()).header("Fabric Loader", installed.get("fabricloader"));
		if (installed.containsKey("fabric-api")) report.header("Fabric API", installed.get("fabric-api"));
		for (Discovery.Language language : discovery.languages(outcome.resolution().loaded())) {
			report.header("Mod language", language.name() + " " + language.version() + " (" + language.source() + ")");
		}
		for (Translated mod : outcome.mods()) {
			List<String> unproven = mod.verdict().unproven();
			for (ModFile.Mod one : mod.mod().file().mods()) {
				report.mod(unproven.isEmpty() ? Report.Status.PASSED : Report.Status.UNPROVEN, one.id(), one.version(), mod.mod().candidate().source(),
						unproven.isEmpty() ? List.of() : List.of(Verdict.shorten(unproven)));
			}
		}
		for (Rejection rejection : outcome.resolution().disabled()) {
			for (ModFile.Mod one : rejection.candidate().file().mods()) {
				report.mod(Report.Status.DISABLED, one.id(), one.version(), rejection.candidate().source(), List.of(rejection.reason()));
			}
		}
		for (Discovery.Refused refused : discovery.refused()) {
			report.mod(Report.Status.DISABLED, refused.file(), "", refused.file(), List.of(refused.reason()));
		}
		outcome.resolution().warnings().forEach(report::warning);
		discovery.warnings(outcome.resolution().loaded()).forEach(report::warning);
	}

	/** A jar's name is its author's to choose, and what it bundles may be named with characters that reorder a line. */
	private static void notLoading(String jar, String reason) {
		LOGGER.warn("Not loading {}: {}", Lines.clean(jar, 300), reason);
	}
}
