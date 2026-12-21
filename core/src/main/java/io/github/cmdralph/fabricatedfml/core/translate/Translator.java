package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayOutputStream;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.access.AccessTransformer;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;

/**
 * Makes what Fabric Loader needs beside each mod's untouched jar, and checks the mod. Both are kept in the cache under
 * everything they depend on: the key covers what is the same for the whole mod, the entry lists the classes of other
 * mods it looked at with their hashes, so another mod's update redoes only what used it.
 */
public final class Translator {
	private static final String FORMAT = "1";
	private static final String OVERLAY = "overlay.jar";
	private static final String TWEAKS = "mod.classtweaker";

	/** @param tweaker the class tweaker's path in the overlay; null, as is the overlay, when the mod needs none */
	public record Translated(ModJar mod, Path overlay, String tweaker, Verdict verdict, boolean fromCache) {
	}

	private record Job(ModJar mod, SafeArchive jar, List<String> access, String key, TranslationCache.Entry cached) {
	}

	private record Prepared(Job job, ClassTweaks tweaks, List<String> broken, List<String> notes) {
	}

	private final Platform platform;
	private final Seams seams;
	private final boolean client;
	private final TranslationCache cache;
	private final String environment;

	/** @param environment everything that is the same for all mods and could change a result: versions, this build, settings */
	public Translator(Platform platform, Seams seams, boolean client, TranslationCache cache, List<String> environment) {
		this.platform = platform;
		this.seams = seams;
		this.client = client;
		this.cache = cache;
		this.environment = String.join("\n", environment);
	}

	/**
	 * @param mods   the mods to load, all with the same {@code loaded} ids
	 * @param jars   those mods' jars, open
	 * @param loaded the ids of all mods that will be there, which decides on mixin configs that ask for some
	 */
	public List<Translated> translate(List<ModJar> mods, OpenJars jars, World world, Set<String> loaded) throws IOException {
		Map<ModJar, List<String>> access = new HashMap<>();
		for (ModJar mod : mods) access.put(mod, accessTransformers(mod, jars.get(mod.path())));
		String opened = Hashing.sha256(access.values().stream().flatMap(List::stream).map(Hashing::sha256).sorted().collect(Collectors.joining("\n")));

		Map<String, String> hashes = new ConcurrentHashMap<>();
		List<Job> jobs = new ArrayList<>();
		for (ModJar mod : mods) {
			String key = Hashing.sha256(String.join("\n", FORMAT, environment, client ? "client" : "server", mod.sha256(), opened,
					configs(mod, loaded).toString()));
			String name = TranslationCache.entryName(FabricMetadata.fabricId(mod.file().first().id()), key);
			Optional<TranslationCache.Entry> entry = cache.lookup(name, TWEAKS).filter(found -> unchanged(found, world, hashes));
			jobs.add(new Job(mod, jars.get(mod.path()), access.get(mod), name, entry.orElse(null)));
		}
		if (jobs.stream().allMatch(job -> job.cached() != null)) return jobs.stream().map(job -> result(job.mod(), job.cached(), true)).toList();

		// Each mod's checks need what every mod opens in the game.
		ClassIndex game = new ClassIndex(world.game());
		ClassTweaks all = new ClassTweaks();
		all.addAll(world.tweaks());
		List<Prepared> prepared = new ArrayList<>();
		for (Job job : jobs) {
			Prepared one = prepare(job, game);
			prepared.add(one);
			all.addAll(one.tweaks());
		}
		Verifier verifier = new Verifier(platform, seams, new ClassIndex(world.game().or(world.base()).or(world.mods()), all, world.additions()), client);
		try {
			return prepared.parallelStream().map(one -> one.job().cached() != null ? result(one.job().mod(), one.job().cached(), true)
					: store(one, verifier, configs(one.job().mod(), loaded), world, hashes)).toList();
		} catch (UncheckedIOException e) {
			throw e.getCause();
		}
	}

	/** The mixin configs that will be applied. */
	private static List<MixinConfig> configs(ModJar mod, Set<String> loaded) {
		return mod.file().mixins().stream().filter(config -> loaded.containsAll(config.requiredMods())).toList();
	}

	/** Files that are listed but not there are skipped, as on the platform. */
	private static List<String> accessTransformers(ModJar mod, SafeArchive jar) throws IOException {
		List<String> texts = new ArrayList<>();
		for (String path : mod.file().accessTransformers()) {
			if (jar.contains(path)) texts.add(jar.readText(path));
		}
		return texts;
	}

	private Prepared prepare(Job job, ClassIndex game) throws IOException {
		if (job.cached() != null) {
			return new Prepared(job, ClassTweaks.read(Files.readString(job.cached().file(TWEAKS))), List.of(), List.of());
		}
		ClassTweaks tweaks = new ClassTweaks();
		List<String> broken = new ArrayList<>();
		List<String> notes = new ArrayList<>();
		for (String text : job.access()) {
			try {
				AccessTransformer.parse(text).convert(game, platform::isTweakable, tweaks, notes);
			} catch (MetadataException e) {
				broken.add(e.getMessage());
			}
		}
		return new Prepared(job, tweaks, broken, notes);
	}

	private Translated store(Prepared one, Verifier verifier, List<MixinConfig> configs, World world, Map<String, String> hashes) {
		Job job = one.job();
		Map<String, String> reads = new ConcurrentHashMap<>();
		Consumer<String> note = name -> {
			if (name.startsWith("java/") || reads.containsKey(name)) return;
			if (!inBase(world, name)) reads.put(name, hash(world, name, hashes));
		};
		Verdict found = verifier.verify(job.jar(), configs, note);
		List<String> broken = new ArrayList<>(one.broken());
		broken.addAll(found.broken());

		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("broken", broken);
		metadata.put("unproven", found.unproven());
		metadata.put("notes", one.notes());
		metadata.put("triggers", found.triggers().stream().sorted().toList());
		metadata.put("reads", new TreeMap<>(reads));
		byte[] text = one.tweaks().write(platform.namespace()).getBytes(StandardCharsets.UTF_8);
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put(TWEAKS, text);
		try {
			if (!one.tweaks().isEmpty()) {
				ByteArrayOutputStream jar = new ByteArrayOutputStream();
				DeterministicJarWriter.write(jar, Map.of(tweakerPath(job.mod()), text));
				files.put(OVERLAY, jar.toByteArray());
			}
			return result(job.mod(), cache.store(job.key(), files, metadata), false);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static String tweakerPath(ModJar mod) {
		return "fabricated-fml/" + FabricMetadata.fabricId(mod.file().first().id()) + ".classtweaker";
	}

	private static Translated result(ModJar mod, TranslationCache.Entry entry, boolean fromCache) {
		boolean overlay = entry.has(OVERLAY);
		return new Translated(mod, overlay ? entry.file(OVERLAY) : null, overlay ? tweakerPath(mod) : null,
				new Verdict(strings(entry, "broken"), strings(entry, "unproven"), Set.copyOf(strings(entry, "triggers"))), fromCache);
	}

	private static List<String> strings(TranslationCache.Entry entry, String key) {
		return entry.metadata().get(key) instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
	}

	private static boolean unchanged(TranslationCache.Entry entry, World world, Map<String, String> hashes) {
		if (!(entry.metadata().get("reads") instanceof Map<?, ?> reads)) return false;
		return reads.entrySet().stream().allMatch(read -> hash(world, String.valueOf(read.getKey()), hashes).equals(read.getValue()));
	}

	private static boolean inBase(World world, String name) {
		try {
			return world.game().read(name) != null || world.base().read(name) != null;
		} catch (IOException e) {
			return false;
		}
	}

	/** The hash of another mod's class, empty when no mod has it. */
	private static String hash(World world, String name, Map<String, String> hashes) {
		return hashes.computeIfAbsent(name, key -> {
			try {
				byte[] data = world.mods().read(key);
				return data == null ? "" : Hashing.sha256(data);
			} catch (IOException e) {
				return "unreadable";
			}
		});
	}
}
