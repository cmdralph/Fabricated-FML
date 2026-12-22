package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.access.AccessTransformer;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.WatchedSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;

/**
 * Makes what Fabric Loader needs beside each mod's untouched jar, and checks the mod. Both are kept in the cache under
 * everything they depend on: the key covers what is the same for the whole mod, the entry lists the classes of other
 * mods it looked at with their hashes, so another mod's update redoes only what used it. Where that update changes what
 * its mixins add to the game, all are redone. A launch that translates again without a broken mod has entries for each
 * round, or the rounds would undo each other's work at every launch.
 */
public final class Translator {
	private static final String FORMAT = "1";
	/** For all of a mod's access transformers together: the platform's own, far longer than any mod's, is a tenth of this. */
	private static final int MAX_ACCESS = 4 << 20;
	/** Characters of the names of other mods' classes a mod looks at, all of which its entry keeps; large mods' take 1 %. */
	private static final int MAX_READS = 4 << 20;
	private static final String OVERLAY = "overlay.jar";
	private static final String TWEAKS = "mod.classtweaker";
	private static final String REPLACED = "its jar changed while the game was starting; start the game again";
	/** In an entry: the hash of what all mixins together add to the game. */
	private static final String ADDED = "allAdditions";

	/** @param tweaker the class tweaker's path in the overlay; null, as is the overlay, when the mod needs none */
	public record Translated(ModJar mod, Path overlay, String tweaker, Verdict verdict, boolean fromCache) {
	}

	/** @param problems why some of its access transformers can't be read */
	private record Access(List<String> texts, List<String> problems) {
	}

	/**
	 * @param known     what the cache has for the mod among its present neighbours
	 * @param additions what its mixins add to other classes; null until that is known
	 * @param cached    the one of {@code known} that also holds with what all mixins add; null when it has to be redone
	 */
	private record Job(ModJar mod, SafeArchive jar, List<SafeArchive> libraries, Access access, List<MixinConfig> configs, String key,
			List<TranslationCache.Entry> known, Map<String, List<String>> additions, TranslationCache.Entry cached) {
		Job in(String state) {
			TranslationCache.Entry fitting = known.stream().filter(entry -> state.equals(entry.metadata().get(ADDED))).findFirst().orElse(null);
			return new Job(mod, jar, libraries, access, configs, key, known, additions, fitting);
		}

		Job adding(Map<String, List<String>> found) {
			return new Job(mod, jar, libraries, access, configs, key, known, found, null);
		}
	}

	private record Prepared(Job job, ClassTweaks tweaks, List<String> broken, List<String> notes) {
	}

	private interface OnJob<S, T> {
		T of(S shared, Job job) throws IOException;
	}

	private final Platform platform;
	private final Seams seams;
	private final TranslationCache cache;
	private final KeyParts parts;
	private final boolean client;
	private final Fence fence;
	/** How often this launch has translated: once more each time a mod turned out broken. */
	private int rounds;

	public Translator(Platform platform, Seams seams, TranslationCache cache, KeyParts parts) {
		this(platform, seams, cache, parts, Fence.Limits.DEFAULT);
	}

	Translator(Platform platform, Seams seams, TranslationCache cache, KeyParts parts, Fence.Limits limits) {
		this.fence = new Fence(limits);
		this.platform = platform;
		this.seams = seams;
		this.cache = cache;
		this.parts = parts;
		this.client = parts.client();
	}

	/**
	 * Translates and checks the mods. Where one takes more time or memory than it may, it is broken, and the others may
	 * come without their files: they have to be translated again without it, as after any broken mod.
	 *
	 * @param mods      the mods to load, all with the same {@code loaded} ids
	 * @param libraries the jars they bundle that are used
	 * @param jars      the jars of both, open
	 * @param loaded    the ids of all mods that will be there, which decides on mixin configs that ask for some
	 */
	public List<Translated> translate(List<ModJar> mods, List<Library> libraries, OpenJars jars, World given, Set<String> loaded) throws IOException {
		WatchedSource game = new WatchedSource(given.game());
		WatchedSource base = new WatchedSource(given.base());
		World world = new World(game, base, given.mods(), given.tweaks(), given.additions(), given.fabric(), given.packages());
		// A jar that is no longer the one that was found is left out, and nothing is kept for it under the old one's hash.
		Map<Boolean, List<ModJar>> found = mods.stream().collect(Collectors.partitioningBy(mod -> isAsFound(mod, libraries, jars)));
		Map<ModJar, Translated> results = new HashMap<>();
		for (ModJar mod : found.get(false)) results.put(mod, refused(mod, REPLACED));
		translate(found.get(true), libraries, jars, world, loaded, () -> {
			game.check();
			base.check();
		}).forEach(one -> results.put(one.mod(), one));
		return mods.stream().map(results::get).toList();
	}

	private boolean isAsFound(ModJar mod, List<Library> libraries, OpenJars jars) {
		if (jars.get(mod.path()) == null) return false;
		if (libraries.stream().anyMatch(library -> library.parent().equals(mod.candidate()) && jars.get(library.path()) == null)) return false;
		try {
			return cache.sha256(mod.path()).equals(mod.sha256());
		} catch (IOException e) {
			return false;
		}
	}

	/** Throws when something could not be read that a result may depend on. */
	private interface Reads {
		void check() throws IOException;
	}

	private List<Translated> translate(List<ModJar> mods, List<Library> libraries, OpenJars jars, World world, Set<String> loaded, Reads failed)
			throws IOException {
		Map<ModJar, Access> access = new HashMap<>();
		for (ModJar mod : mods) access.put(mod, accessTransformers(mod, jars.get(mod.path())));
		String opened = Hashing.sha256(access.values().stream().flatMap(one -> one.texts().stream()).map(Hashing::sha256).sorted()
				.collect(Collectors.joining("\n")));

		Map<String, String> hashes = new ConcurrentHashMap<>();
		fence.restart();
		int round = rounds++;
		List<Job> jobs = new ArrayList<>();
		for (ModJar mod : mods) {
			List<Path> bundled = libraries.stream().filter(library -> library.parent().equals(mod.candidate())).map(Library::path).toList();
			List<MixinConfig> configs = MixinConfigs.applied(mod.file(), loaded);
			String key = Hashing.sha256(String.join("\n", FORMAT, parts.text(), mod.sha256(), opened, configs.toString(),
					bundled.stream().map(TranslationCache::nestedSha).toList().toString(),
					contested(Stream.concat(Stream.of(mod.path()), bundled.stream()).map(jars::get).toList(), jars, world, hashes).toString()));
			String name = TranslationCache.entryName(FabricMetadata.fabricId(mod.file().first().id()), key);
			// Each round has other neighbours, so each keeps an entry of its own; what an earlier one found may still hold.
			List<TranslationCache.Entry> known = new ArrayList<>();
			for (int i = round; i >= 0; i--) cache.lookup(inRound(name, i), TWEAKS).filter(found -> unchanged(found, world, hashes)).ifPresent(known::add);
			SafeArchive jar = jars.get(mod.path());
			jobs.add(new Job(mod, jar, bundled.stream().map(jars::get).toList(), access.get(mod), configs, inRound(name, round), known,
					known.isEmpty() ? null : additions(known.get(0)), null));
		}
		Map<ModJar, String> refused = new HashMap<>();
		List<Map<String, List<String>>> found = fenced(jobs.stream().filter(job -> job.additions() == null).toList(),
				() -> verifier(world, world.tweaks(), world.additions()), (verifier, job) -> verifier.additions(job.jar(), job.configs()), refused);
		if (!refused.isEmpty()) return without(mods, refused);
		Iterator<Map<String, List<String>>> next = found.iterator();
		jobs.replaceAll(job -> job.additions() == null ? job.adding(next.next()) : job);
		// Any mod may use what another's mixins add to the game, so a result holds only as long as all of that is the same.
		Map<String, List<String>> added = new TreeMap<>();
		world.additions().forEach((target, members) -> added.put(target, new ArrayList<>(members)));
		for (Job job : jobs) job.additions().forEach((target, members) -> added.computeIfAbsent(target, key -> new ArrayList<>()).addAll(members));
		added.replaceAll((target, members) -> members.stream().distinct().sorted().toList());
		String state = state(added, world.tweaks());
		jobs.replaceAll(job -> job.in(state));
		if (jobs.stream().allMatch(job -> job.cached() != null)) {
			return jobs.stream().map(job -> result(job.mod(), job.cached(), true)).toList();
		}

		// Each mod's checks need what every mod opens in the game.
		ClassTweaks all = new ClassTweaks();
		all.addAll(world.tweaks());
		for (Job job : jobs) {
			if (job.cached() != null) all.addAll(ClassTweaks.read(Files.readString(job.cached().file(TWEAKS))));
		}
		List<Job> open = jobs.stream().filter(job -> job.cached() == null).toList();
		List<Prepared> prepared = fenced(open, () -> new ClassIndex(world.game()), (game, job) -> prepare(job, game), refused);
		if (!refused.isEmpty()) return without(mods, refused);
		prepared.forEach(one -> all.addAll(one.tweaks()));
		Map<Job, Prepared> byJob = new IdentityHashMap<>();
		prepared.forEach(one -> byJob.put(one.job(), one));
		List<Translated> stored = fenced(open, () -> verifier(world, all, added),
				(verifier, job) -> store(byJob.get(job), verifier, state, world, hashes, failed), refused);
		Map<ModJar, Translated> results = new HashMap<>();
		for (Job job : jobs) {
			if (job.cached() != null) results.put(job.mod(), result(job.mod(), job.cached(), true));
		}
		stored.stream().filter(Objects::nonNull).forEach(one -> results.put(one.mod(), one));
		refused.forEach((mod, reason) -> results.put(mod, refused(mod, reason)));
		return mods.stream().map(results::get).toList();
	}

	private Verifier verifier(World world, ClassTweaks tweaks, Map<String, List<String>> additions) {
		return new Verifier(platform, seams, new ClassIndex(world.game().or(world.base()).or(world.mods()), tweaks, additions), world.packages(), client);
	}

	/** @param refused gets the mods that took too much, whose results are null */
	private <S, T> List<T> fenced(List<Job> jobs, Supplier<S> shared, OnJob<S, T> work, Map<ModJar, String> refused) throws IOException {
		List<Fence.Outcome<T>> outcomes = fence.run(jobs.stream().map(job -> job.mod().outermost()).toList(), shared,
				(common, i) -> work.of(common, jobs.get(i)));
		List<T> values = new ArrayList<>();
		for (int i = 0; i < jobs.size(); i++) {
			if (outcomes.get(i).problem() != null) refused.put(jobs.get(i).mod(), outcomes.get(i).problem());
			values.add(outcomes.get(i).value());
		}
		return values;
	}

	private static Translated refused(ModJar mod, String reason) {
		return new Translated(mod, null, null, new Verdict(List.of(reason), List.of(), Set.of()), false);
	}

	private static List<Translated> without(List<ModJar> mods, Map<ModJar, String> refused) {
		return mods.stream().map(mod -> refused.containsKey(mod) ? refused(mod, refused.get(mod))
				: new Translated(mod, null, null, new Verdict(List.of(), List.of(), Set.of()), false)).toList();
	}

	/**
	 * Those classes in a mod's jars of which another mod may have a copy, with the hash of the copy that will be used.
	 * There are hardly ever any.
	 */
	private static Map<String, String> contested(List<SafeArchive> own, OpenJars jars, World world, Map<String, String> hashes) {
		Map<String, String> contested = new TreeMap<>();
		Map<String, Boolean> inFabric = new HashMap<>();
		for (SafeArchive jar : own) {
			for (String entry : jar.classEntryNames()) {
				String name = entry.substring(0, entry.length() - ".class".length());
				String folder = name.substring(0, Math.max(0, name.lastIndexOf('/')));
				if (!jars.isFrom(jar, name) || inFabric.computeIfAbsent(folder, one -> one.isEmpty() || world.fabric().test(one.replace('/', '.')))) {
					contested.put(name, hash(world, name, hashes));
				}
			}
		}
		return contested;
	}

	/** The hash of what is open in the game and added to it, taken piece by piece: together it may be very long. */
	private String state(Map<String, List<String>> added, ClassTweaks tweaks) {
		MessageDigest digest = Hashing.sha256Digest();
		added.forEach((target, members) -> digest.update(Hashing.sha256(target + "\n" + String.join("\n", members)).getBytes(StandardCharsets.UTF_8)));
		digest.update(tweaks.write(platform.namespace()).getBytes(StandardCharsets.UTF_8));
		return HexFormat.of().formatHex(digest.digest());
	}

	private static String inRound(String name, int round) {
		return round == 0 ? name : name + "." + round;
	}

	/** Files that are listed but not there are skipped, as on the platform. */
	private static Access accessTransformers(ModJar mod, SafeArchive jar) {
		Access access = new Access(new ArrayList<>(), new ArrayList<>());
		int room = MAX_ACCESS;
		for (String path : new LinkedHashSet<>(mod.file().accessTransformers())) {
			try {
				byte[] data = jar.read(path, room);
				if (data != null) {
					room -= data.length;
					access.texts().add(new String(data, StandardCharsets.UTF_8));
				}
			} catch (ArchiveException e) {
				access.problems().add("its access transformer can't be read: " + e.getMessage());
			}
		}
		return access;
	}

	private Prepared prepare(Job job, ClassIndex game) {
		ClassTweaks tweaks = new ClassTweaks();
		List<String> broken = new ArrayList<>(job.access().problems());
		List<String> notes = new ArrayList<>();
		for (String text : job.access().texts()) {
			try {
				AccessTransformer.parse(text).convert(game, platform::isTweakable, tweaks, notes);
			} catch (MetadataException e) {
				broken.add(e.getMessage());
			}
		}
		return new Prepared(job, tweaks, broken, notes);
	}

	private Translated store(Prepared one, Verifier verifier, String state, World world, Map<String, String> hashes, Reads failed)
			throws IOException {
		Job job = one.job();
		Map<String, String> reads = new ConcurrentHashMap<>();
		AtomicLong length = new AtomicLong();
		Consumer<String> note = name -> {
			if (name.startsWith("java/") || reads.containsKey(name) || length.get() > MAX_READS) return;
			if (!inBase(world, name) && reads.put(name, hash(world, name, hashes)) == null) length.addAndGet(name.length());
		};
		Verdict found = verifier.verify(job.jar(), job.libraries(), job.configs(), note);
		List<String> broken = new ArrayList<>(one.broken());
		broken.addAll(found.broken());
		if (length.get() > MAX_READS) broken.add("it names more classes of other mods than can be kept track of");

		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("broken", broken);
		metadata.put("unproven", found.unproven());
		metadata.put("notes", one.notes());
		metadata.put("triggers", found.triggers().stream().sorted().toList());
		metadata.put("reads", new TreeMap<>(reads));
		metadata.put("additions", new TreeMap<>(job.additions()));
		metadata.put(ADDED, state);
		byte[] text = one.tweaks().write(platform.namespace()).getBytes(StandardCharsets.UTF_8);
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put(TWEAKS, text);
		failed.check();
		if (!one.tweaks().isEmpty()) {
			ByteArrayOutputStream jar = new ByteArrayOutputStream();
			DeterministicJarWriter.write(jar, Map.of(tweakerPath(job.mod()), text));
			files.put(OVERLAY, jar.toByteArray());
		}
		return result(job.mod(), cache.store(job.key(), files, metadata), false);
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
		return strings(entry.metadata().get(key));
	}

	private static List<String> strings(Object value) {
		return value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
	}

	private static Map<String, List<String>> additions(TranslationCache.Entry entry) {
		Map<String, List<String>> additions = new HashMap<>();
		if (entry.metadata().get("additions") instanceof Map<?, ?> all) {
			all.forEach((target, members) -> additions.put(String.valueOf(target), strings(members)));
		}
		return additions;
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
