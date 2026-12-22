package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.bridge.LoaderBridge.Addition;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.WatchedSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.report.Report;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods;
import io.github.cmdralph.fabricatedfml.core.translate.KeyParts;
import io.github.cmdralph.fabricatedfml.core.translate.MixinConfigs;
import io.github.cmdralph.fabricatedfml.core.translate.ModJar;
import io.github.cmdralph.fabricatedfml.core.translate.OpenJars;
import io.github.cmdralph.fabricatedfml.core.translate.Platform;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;
import io.github.cmdralph.fabricatedfml.core.translate.Translator;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;
import io.github.cmdralph.fabricatedfml.core.translate.World;
import io.github.cmdralph.fabricatedfml.core.world.InstalledNow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Finds the platform's mods, translates and checks them, and hands those that can work to Fabric Loader. */
final class Launch {
	static final String MOD_ID = "fabricated-fml";
	private static final String FILES = "fabricated-fml/";
	private static final String RUNTIME = "META-INF/fabricated-fml/runtime.jar";
	private static final int MAX_REASONS = 10;
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated-FML");

	private final LoaderBridge loader;
	private final Report report = new Report();
	private Platform platform;
	private TranslationCache cache;
	private Discovery discovery;
	private Seams seams;
	private Path runtime;
	private Environment environment;
	private KeyParts keyParts;
	private List<Installed> fabric;
	private Map<String, List<String>> fabricAdditions;
	private Translator translator;
	// By jar: a mod is looked at again when another turns out broken.
	private final Set<String> translated = new HashSet<>();
	private final Set<String> reused = new HashSet<>();

	/** What is left once every mod that can't work is out. */
	private record Outcome(Resolution resolution, List<Translated> mods, List<Library> libraries) {
	}

	Launch(LoaderBridge loader) {
		this.loader = loader;
	}

	void run() throws IOException, JsonException, ReflectiveOperationException {
		long start = System.nanoTime();
		platform = Platform.parse(text("platform.json"));
		List<Path> jars = candidates();
		Path settings = loader.configDir().resolve(Config.FILE_NAME);
		if (jars.isEmpty()) {
			WorldGuard.set(new WorldGuard(InstalledNow.of(List.of(), List.of(), List.of()), () -> others(loader.installed()).keySet(), settings));
			return;
		}

		Config.Loaded config = Config.load(settings);
		config.warnings().forEach(report::warning);
		cache = new TranslationCache(loader.gameDir(), true, true);
		Path self = loader.jar(MOD_ID);
		String build = cache.sha256(self);
		runtime = runtime(build);
		Map<String, String> installed = loader.installed();
		environment = new Environment(loader.isClient(), Map.of("minecraft", platform.minecraft(), platform.id(), platform.version()), others(installed),
				platform.loaders());
		seams = Seams.parse(text("seams.json"));
		keyParts = new KeyParts(build, installed.get("minecraft"), installed.get("fabricloader"), installed.get("fabric-api"), platform.version(),
				cache.sha256(loader.mixinJar()), librariesHash(), Runtime.version().feature(), loader.isClient(), config.config().fingerprint());
		translator = new Translator(platform, seams, cache, keyParts);
		fabric = loader.mods();

		discovery = new Discovery(platform, cache);
		jars.forEach(discovery::add);
		environment = environment.askedBy(discovery.mods().stream().map(ModJar::file).toList());
		Outcome outcome = settle(config.config());
		add(outcome);
		write(outcome);
		WorldGuard.set(new WorldGuard(InstalledNow.of(outcome.resolution().loaded(), outcome.resolution().disabled(), discovery.refused()),
				environment.fabric()::keySet, settings));
		cache.finish(config.config().cacheUnusedLaunches());
		LOGGER.info("{} of {} {} mods loaded in {} ms ({} translated, {} from the cache). Details: {}", outcome.mods().size(),
				outcome.mods().size() + outcome.resolution().disabled().size() + discovery.refused().size(), platform.name(),
				(System.nanoTime() - start) / 1_000_000, translated.size(), reused.size(), Report.PATH);
	}

	private String librariesHash() throws IOException, ReflectiveOperationException {
		StringBuilder hashes = new StringBuilder();
		for (Path jar : loader.libraryJars()) hashes.append(cache.sha256(jar)).append('\n');
		return Hashing.sha256(hashes.toString());
	}

	private String text(String file) throws IOException {
		return Files.readString(loader.file(MOD_ID, FILES + file));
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
	private Path runtime(String build) throws IOException {
		Path known = cache.nested(build, RUNTIME).orElse(null);
		if (known != null) return known;
		return cache.storeNested(out -> Files.copy(loader.file(MOD_ID, RUNTIME), out), build, RUNTIME);
	}

	/** Fabric's mods, without the parts of the game and of ourselves. */
	private Map<String, String> others(Map<String, String> installed) throws IOException {
		Map<String, String> others = new HashMap<>(installed);
		others.keySet().removeAll(Set.of("minecraft", "java", "fabricloader", MOD_ID));
		// A jar for both platforms may go by another id on each.
		Set<Path> loaded = loader.jars();
		for (Path jar : jars()) {
			if (loaded.contains(jar.toRealPath())) Discovery.alsoFor(jar, platform).forEach(others::putIfAbsent);
		}
		return others;
	}

	/** Drops what can't work, and what needs it, until all that is left can. */
	private Outcome settle(Config config) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, String> unusable = new LinkedHashMap<>(discovery.unsupported());
		Map<Candidate, ModJar> byCandidate = new HashMap<>();
		for (ModJar mod : discovery.mods()) {
			if (mod.file().mods().stream().noneMatch(one -> config.disabledMods().contains(one.id()))) byCandidate.put(mod.candidate(), mod);
			else unusable.put(mod.candidate(), "turned off in config/" + Config.FILE_NAME);
		}
		Resolution resolution = Resolver.resolve(List.copyOf(byCandidate.keySet()), unusable, environment);
		while (true) {
			Map<Candidate, String> broken = new LinkedHashMap<>();
			Set<String> ids = ids(resolution);
			List<ModJar> loading = resolution.loaded().stream().map(byCandidate::get).toList();
			List<Library> libraries = discovery.libraries(resolution.loaded(), broken);
			MixinConfigs.unfit(loading, platform, ids, loader.mixinConfigs(), ourConfigs()).forEach(broken::putIfAbsent);
			List<Translated> result = List.of();
			if (broken.isEmpty()) {
				result = translate(loading, libraries, ids);
				for (Translated one : result) {
					if (!one.verdict().broken().isEmpty()) broken.put(one.mod().candidate(), shorten(one.verdict().broken()));
				}
			}
			if (broken.isEmpty()) return new Outcome(resolution, result, libraries);
			resolution = Resolver.without(resolution, broken, environment);
		}
	}

	private Set<String> ids(Resolution resolution) {
		Set<String> ids = new HashSet<>(environment.fabric().keySet());
		ids.addAll(environment.provided().keySet());
		for (Candidate candidate : resolution.loaded()) candidate.file().mods().forEach(mod -> ids.add(mod.id()));
		return ids;
	}

	/** The runtime library's and every seam's. */
	private List<String> ourConfigs() throws IOException, JsonException {
		List<String> configs = new ArrayList<>();
		for (Object config : (List<?>) Json.parseObject(text("runtime.json")).get("mixins")) configs.add(String.valueOf(config));
		for (Seams.Seam seam : seams.all()) configs.addAll(seam.configs());
		return configs;
	}

	private List<Translated> translate(List<ModJar> mods, List<Library> libraries, Set<String> ids)
			throws IOException, JsonException, ReflectiveOperationException {
		List<Path> all = new ArrayList<>(mods.stream().map(ModJar::path).toList());
		all.addAll(libraries.stream().map(Library::path).toList());
		try (OpenJars jars = new OpenJars(all); OpenJars platformJar = new OpenJars(List.of(runtime)); LoaderBridge.Libraries classPath = loader.libraries()) {
			ClassShapes shapes = ClassShapes.parse(text("shapes.json"));
			ClassBytesSource game = shapes.over(loader.gameClasses()).memoised();
			if (fabricAdditions == null) fabricAdditions = fabricAdditions(game);
			ClassTweaks tweaks = ClassTweaks.read(platformJar.get(runtime).readText(FILES + "runtime.classtweaker"));
			tweaks.addAll(InstalledMods.tweaks(fabric));
			Map<String, List<String>> added = additions(Json.parseObject(platformJar.get(runtime).readText(FILES + "additions.json"), Integer.MAX_VALUE));
			fabricAdditions.forEach((target, members) -> added.computeIfAbsent(target, key -> new ArrayList<>()).addAll(members));
			World world = new World(game, platformJar.or(classPath), loader.modClasses().or(jars), tweaks, shapes.withConstructors(added),
					loader::modHasPackage, new Packages(loader::gameHasPackage, () -> Stream.of(platformJar.names(), classPath.names())));
			List<Translated> result = translator.translate(mods, libraries, jars, world, ids);
			for (Translated one : result) {
				if (!one.fromCache()) translated.add(one.mod().sha256());
				else if (!translated.contains(one.mod().sha256())) reused.add(one.mod().sha256());
			}
			return result;
		}
	}

	/** What the Fabric mods' mixins add to the game, looked at again only when one of the mods changes. */
	private Map<String, List<String>> fabricAdditions(ClassBytesSource game) throws IOException {
		List<String> parts = new ArrayList<>(List.of(keyParts.text()));
		boolean packed = true;
		for (Path jar : new TreeSet<>(loader.jars())) {
			// A folder, as in a development environment, may change at any time.
			if (Files.isDirectory(jar)) packed = false;
			else parts.add(cache.sha256(jar));
		}
		String name = TranslationCache.entryName("fabric-mods", Hashing.sha256(String.join("\n", parts)));
		TranslationCache.Entry known = packed ? cache.lookup(name).orElse(null) : null;
		if (known != null && known.metadata().get("additions") instanceof Map<?, ?> found) return additions(found);
		WatchedSource classes = new WatchedSource(game.or(loader.modClasses()));
		Map<String, List<String>> additions = InstalledMods.additions(fabric, new ClassIndex(classes), loader.isClient());
		classes.check();
		loader.checkReads();
		if (packed) cache.store(name, Map.of(), Map.of("additions", new TreeMap<>(additions)));
		return additions;
	}

	private static Map<String, List<String>> additions(Map<?, ?> json) {
		Map<String, List<String>> additions = new HashMap<>();
		json.forEach((target, members) -> {
			if (members instanceof List<?> list) additions.put(String.valueOf(target), new ArrayList<>(list.stream().map(String::valueOf).toList()));
		});
		return additions;
	}

	private void add(Outcome outcome) throws IOException, JsonException, ReflectiveOperationException {
		if (outcome.mods().isEmpty()) return;
		Set<String> triggers = new TreeSet<>();
		outcome.mods().forEach(mod -> triggers.addAll(mod.verdict().triggers()));
		Map<String, Object> metadata = new LinkedHashMap<>(Json.parseObject(text("runtime.json")));
		List<Object> configs = new ArrayList<>((List<?>) metadata.get("mixins"));
		for (Seams.Seam seam : seams.needed(triggers)) configs.addAll(seam.configs());
		metadata.put("mixins", configs);

		List<Addition> additions = new ArrayList<>();
		additions.add(new Addition(Json.write(metadata, true), List.of(runtime)));
		if (!outcome.libraries().isEmpty()) {
			additions.add(new Addition(Json.write(Map.of("schemaVersion", 1, "id", MOD_ID + "-libraries", "version", platform.version(),
					"name", "Libraries of " + platform.name() + " mods"), true), outcome.libraries().stream().map(Library::path).toList()));
		}
		Set<String> ids = ids(outcome.resolution());
		for (Translated mod : outcome.mods()) {
			List<Path> jars = mod.overlay() == null ? List.of(mod.mod().path()) : List.of(mod.overlay(), mod.mod().path());
			List<String> texts;
			try {
				texts = FabricMetadata.write(mod.mod().file(), platform, mod.tweaker(), ids);
			} catch (MetadataException e) {
				throw new IllegalStateException("Metadata that was fine before isn't now", e);
			}
			for (String text : texts) additions.add(new Addition(text, jars));
		}
		LaunchState.set(new LaunchState(loader.isClient(), loader.gameDir(), platform.minecraft(), platform.version(), runtime,
				outcome.mods().stream().map(mod -> mod.mod().path()).toList(), environment.fabricMods()));
		loader.add(additions);
	}

	private void write(Outcome outcome) throws IOException {
		Map<String, String> installed = loader.installed();
		report.header("Minecraft", platform.minecraft() + (loader.isClient() ? " client" : " server")).header("Fabricated-FML", installed.get(MOD_ID))
				.header(platform.name(), platform.version()).header("Fabric Loader", installed.get("fabricloader"));
		if (installed.containsKey("fabric-api")) report.header("Fabric API", installed.get("fabric-api"));
		report.translations(translated.size(), reused.size());
		for (Translated mod : outcome.mods()) {
			List<String> unproven = mod.verdict().unproven();
			for (ModFile.Mod one : mod.mod().file().mods()) {
				report.mod(unproven.isEmpty() ? Report.Status.PASSED : Report.Status.UNPROVEN, one.id(), one.version(), mod.mod().candidate().source(),
						unproven.isEmpty() ? List.of() : List.of(shorten(unproven)));
			}
		}
		for (Rejection rejection : outcome.resolution().disabled()) {
			for (ModFile.Mod one : rejection.candidate().file().mods()) {
				report.mod(Report.Status.DISABLED, one.id(), one.version(), rejection.candidate().source(), List.of(rejection.reason()));
			}
			LOGGER.warn("Not loading {}: {}", rejection.candidate().source(), rejection.reason());
		}
		for (Discovery.Refused refused : discovery.refused()) {
			report.mod(Report.Status.DISABLED, refused.file(), "", refused.file(), List.of(refused.reason()));
			LOGGER.warn("Not loading {}: {}", refused.file(), refused.reason());
		}
		outcome.resolution().warnings().forEach(report::warning);
		report.write(loader.gameDir());
	}

	private static String shorten(List<String> reasons) {
		String shown = String.join("; ", reasons.subList(0, Math.min(MAX_REASONS, reasons.size())));
		return reasons.size() > MAX_REASONS ? shown + "; and " + (reasons.size() - MAX_REASONS) + " more" : shown;
	}
}
