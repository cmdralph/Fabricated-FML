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
import java.util.TreeSet;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.bridge.LoaderBridge.Addition;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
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
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;
import io.github.cmdralph.fabricatedfml.core.translate.ModJar;
import io.github.cmdralph.fabricatedfml.core.translate.OpenJars;
import io.github.cmdralph.fabricatedfml.core.translate.Platform;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;
import io.github.cmdralph.fabricatedfml.core.translate.Translator;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;
import io.github.cmdralph.fabricatedfml.core.translate.World;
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
	private Path runtime;
	private Environment environment;
	private Translator translator;
	// By jar: a mod is looked at again when another turns out broken.
	private final Set<String> translated = new HashSet<>();
	private final Set<String> reused = new HashSet<>();

	/** What is left once every mod that can't work is out. */
	private record Outcome(Resolution resolution, List<Translated> mods, List<Path> libraries) {
	}

	Launch(LoaderBridge loader) {
		this.loader = loader;
	}

	void run() throws IOException, JsonException, ReflectiveOperationException {
		long start = System.nanoTime();
		platform = Platform.parse(text("platform.json"));
		List<Path> jars = candidates();
		if (jars.isEmpty()) return;

		Config.Loaded config = Config.load(loader.configDir().resolve(Config.FILE_NAME));
		config.warnings().forEach(report::warning);
		cache = new TranslationCache(loader.gameDir(), true, true);
		Path self = loader.jar(MOD_ID);
		String build = cache.sha256(self);
		runtime = runtime(build);
		Map<String, String> installed = loader.installed();
		environment = new Environment(loader.isClient(), Map.of("minecraft", platform.minecraft(), platform.id(), platform.version()), others(installed),
				platform.loaders());
		Seams seams = Seams.parse(text("seams.json"));
		translator = new Translator(platform, seams, loader.isClient(), cache, List.of(build, "minecraft " + installed.get("minecraft"),
				"loader " + installed.get("fabricloader"), "fabric-api " + installed.get("fabric-api"), "java " + Runtime.version().feature(),
				config.config().fingerprint()));

		discovery = new Discovery(platform, cache);
		jars.forEach(discovery::add);
		Outcome outcome = settle(enabled(discovery.mods(), config.config()));
		add(outcome, seams);
		write(outcome);
		cache.finish(config.config().cacheUnusedLaunches());
		LOGGER.info("{} of {} {} mods loaded in {} ms ({} translated, {} from the cache). Details: {}", outcome.mods().size(),
				outcome.mods().size() + outcome.resolution().disabled().size() + discovery.refused().size(), platform.name(),
				(System.nanoTime() - start) / 1_000_000, translated.size(), reused.size(), Report.PATH);
	}

	private String text(String file) throws IOException {
		return Files.readString(loader.file(MOD_ID, FILES + file));
	}

	private List<Path> candidates() throws IOException {
		if (!Files.isDirectory(loader.modsDir())) return List.of();
		try (Stream<Path> files = Files.list(loader.modsDir())) {
			return files.filter(file -> file.getFileName().toString().endsWith(".jar") && Files.isRegularFile(file)).sorted()
					.filter(file -> Discovery.isCandidate(file, platform)).toList();
		}
	}

	/** The runtime library, taken out of our own jar only when a mod needs it. */
	private Path runtime(String build) throws IOException {
		Path known = cache.nested(build, RUNTIME).orElse(null);
		if (known != null) return known;
		return cache.storeNested(out -> Files.copy(loader.file(MOD_ID, RUNTIME), out), build, RUNTIME);
	}

	/** Fabric's mods, without the parts of the game and of ourselves. */
	private static Map<String, String> others(Map<String, String> installed) {
		Map<String, String> others = new HashMap<>(installed);
		others.keySet().removeAll(Set.of("minecraft", "java", "fabricloader", MOD_ID));
		return others;
	}

	private List<ModJar> enabled(List<ModJar> mods, Config config) {
		List<ModJar> enabled = new ArrayList<>();
		for (ModJar mod : mods) {
			if (mod.file().mods().stream().noneMatch(one -> config.disabledMods().contains(one.id()))) enabled.add(mod);
			else disabled(mod.candidate(), "turned off in config/" + Config.FILE_NAME);
		}
		return enabled;
	}

	/** Drops what can't work, and what needs it, until all that is left can. */
	private Outcome settle(List<ModJar> mods) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, ModJar> byCandidate = new HashMap<>();
		for (ModJar mod : mods) byCandidate.put(mod.candidate(), mod);
		Resolution resolution = Resolver.resolve(List.copyOf(byCandidate.keySet()), environment);
		while (true) {
			Map<Candidate, String> broken = new LinkedHashMap<>();
			Set<String> ids = ids(resolution);
			List<ModJar> loading = resolution.loaded().stream().map(byCandidate::get).toList();
			List<Path> libraries = discovery.libraries(resolution.loaded(), broken);
			unfitMixins(loading, ids, broken);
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

	/** Mixin configs Fabric Loader or Mixin would stop the game for. */
	private void unfitMixins(List<ModJar> mods, Set<String> ids, Map<Candidate, String> broken) {
		Map<String, String> owners = new HashMap<>(loader.mixinConfigs());
		for (ModJar mod : mods) {
			try {
				FabricMetadata.write(mod.file(), platform, null, ids);
			} catch (MetadataException e) {
				broken.putIfAbsent(mod.candidate(), e.getMessage());
			}
			for (ModFile.MixinConfig config : mod.file().mixins()) {
				String owner = owners.putIfAbsent(config.config(), mod.file().first().id());
				if (owner != null) broken.putIfAbsent(mod.candidate(), "its mixin config " + config.config() + " has the same name as one of " + owner);
			}
		}
	}

	private List<Translated> translate(List<ModJar> mods, List<Path> libraries, Set<String> ids)
			throws IOException, JsonException, ReflectiveOperationException {
		List<Path> all = new ArrayList<>(mods.stream().map(ModJar::path).toList());
		all.addAll(libraries);
		try (OpenJars jars = new OpenJars(all); OpenJars platformJar = new OpenJars(List.of(runtime)); LoaderBridge.Libraries classPath = loader.libraries()) {
			ClassShapes shapes = ClassShapes.parse(text("shapes.json"));
			World world = new World(shapes.over(loader.gameClasses()).memoised(), platformJar.or(classPath), loader.modClasses().or(jars),
					ClassTweaks.read(platformJar.get(runtime).readText(FILES + "runtime.classtweaker")),
					shapes.withConstructors(additions(platformJar.get(runtime).readText(FILES + "additions.json"))));
			List<Translated> result = translator.translate(mods, jars, world, ids);
			for (Translated one : result) {
				if (!one.fromCache()) translated.add(one.mod().sha256());
				else if (!translated.contains(one.mod().sha256())) reused.add(one.mod().sha256());
			}
			return result;
		}
	}

	private static Map<String, List<String>> additions(String text) throws JsonException {
		Map<String, List<String>> additions = new HashMap<>();
		Json.parseObject(text, Integer.MAX_VALUE).forEach((target, members) -> {
			if (members instanceof List<?> list) additions.put(target, list.stream().map(String::valueOf).toList());
		});
		return additions;
	}

	private void add(Outcome outcome, Seams seams) throws IOException, JsonException, ReflectiveOperationException {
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
					"name", "Libraries of " + platform.name() + " mods"), true), outcome.libraries()));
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
				outcome.mods().stream().map(mod -> mod.mod().path()).toList()));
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
		for (Rejection rejection : outcome.resolution().disabled()) disabled(rejection.candidate(), rejection.reason());
		for (Discovery.Refused refused : discovery.refused()) {
			report.mod(Report.Status.DISABLED, refused.id(), refused.version(), refused.file(), List.of(refused.reason()));
			LOGGER.warn("Not loading {}: {}", refused.file(), refused.reason());
		}
		outcome.resolution().warnings().forEach(report::warning);
		report.write(loader.gameDir());
	}

	private void disabled(Candidate candidate, String reason) {
		for (ModFile.Mod one : candidate.file().mods()) {
			report.mod(Report.Status.DISABLED, one.id(), one.version(), candidate.source(), List.of(reason));
		}
		LOGGER.warn("Not loading {}: {}", candidate.source(), reason);
	}

	private static String shorten(List<String> reasons) {
		String shown = String.join("; ", reasons.subList(0, Math.min(MAX_REASONS, reasons.size())));
		return reasons.size() > MAX_REASONS ? shown + "; and " + (reasons.size() - MAX_REASONS) + " more" : shown;
	}
}
