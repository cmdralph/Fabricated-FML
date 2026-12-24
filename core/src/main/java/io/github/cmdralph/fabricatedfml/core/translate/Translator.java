package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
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
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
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
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.mixin.MovedPoints;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;

/**
 * Makes what Fabric Loader needs beside each mod's untouched jar, and checks the mod. Both are kept in the cache under
 * everything they depend on: the key covers what is the same for the whole mod, the entry lists the classes of other
 * mods it looked at with their hashes, so another mod's update redoes only what used it. Where that update changes what
 * its mixins add to the game, all are redone. A launch that translates again without a broken mod has entries for each
 * round, or the rounds would undo each other's work at every launch.
 */
public final class Translator {
	private static final String FORMAT = "2";
	/** For all of a mod's access transformers together: the platform's own, far longer than any mod's, is a tenth of this. */
	private static final int MAX_ACCESS = 4 << 20;
	/** Characters of the names of other mods' classes a mod looks at, all of which its entry keeps; large mods' take 1 %. */
	static final int MAX_READS = 4 << 20;
	static final String TOO_MANY_READS = "it names more classes of other mods than can be kept track of";
	/**
	 * For the interfaces that the mixins of one jar in the mods folder give to classes, its bundled mods' included: every
	 * mod that uses such a class has to look at them. Counts the names and {@link #TEXT} for each; real jars reach 13,000.
	 */
	private static final int MAX_INTERFACES = 256 << 10;
	/** The most of them for one class; real jars reach 9. */
	private static final int MAX_INTERFACES_EACH = 256;
	private static final String OVERLAY = "overlay.jar";
	/** Where the overlay has our own file. */
	static final String FOLDER = "fabricated-fml/";
	private static final String TWEAKS = "mod.classtweaker";
	private static final String REPLACED = "its jar changed while the game was starting; start the game again";
	static final String TOO_MANY_INTERFACES = "its mixins give classes more interfaces than can be kept track of";
	/** In an entry: the hash of what all mixins together add to the game. */
	private static final String ADDED = "allAdditions";
	/** In an entry: about how many bytes were counted for its content, without the additions. */
	private static final String SIZE = "size";

	/** How often mods are looked at anew because something touched their jars meanwhile. */
	private static final int MAX_TRIES = 3;

	/** What a text takes in memory besides its characters. */
	private static final int TEXT = 64;

	/**
	 * @param tweaker the class tweaker's path in the overlay; null, as is the overlay, when the mod needs none
	 * @param copied  the other mods that have a class of this one too, but not the same, and whose copy is the one used
	 * @param ranOut  whether its jar took too much time or memory, which may be due to what was there beside it
	 * @param lost    whether no look at the mods can be with any of its jar in this launch, whatever else is there: all has to
	 *                begin again without it
	 */
	public record Translated(ModJar mod, Path overlay, String tweaker, Verdict verdict, boolean fromCache, Set<Candidate> copied, boolean ranOut,
			boolean lost) {
		private Translated(ModJar mod, String broken, boolean ranOut, boolean lost) {
			this(mod, null, null, new Verdict(List.of(broken), List.of(), Set.of()), false, Set.of(), ranOut, lost);
		}

		static Translated replaced(ModJar mod) {
			return new Translated(mod, REPLACED, false, true);
		}

		/** One that can't be there with another mod, whatever each is like alone. */
		static Translated clashing(ModJar mod, String reason) {
			return new Translated(mod, reason, false, false);
		}
	}

	/**
	 * What decides whether an earlier translation still holds, besides the mod's jar itself.
	 *
	 * @param access    the hashes of its access transformers
	 * @param contested the hash of {@link #contested}
	 * @param copied    as in {@link Translated}
	 */
	private record Surroundings(List<String> access, String contested, Set<Candidate> copied) {
	}

	/** @param problems why some of its access transformers can't be read */
	private record Access(List<String> texts, List<String> problems) {
	}

	/**
	 * @param own       the hash of each jar it bundles, with the configs of that which are shadowed
	 * @param access    the hashes of its access transformers
	 * @param known     what the cache has for the mod among its present neighbours
	 * @param additions what its mixins add to other classes; null until that is known
	 * @param cached    the one of {@code known} that also holds with what all mixins add; null when it has to be redone
	 */
	private record Job(ModJar mod, SafeArchive jar, List<Verifier.Bundled> libraries, List<String> own, Set<Candidate> copied,
			List<MixinConfig> configs, List<String> access, String key, List<TranslationCache.Entry> known, Map<String, List<String>> additions, TranslationCache.Entry cached) {
		Job in(String state) {
			TranslationCache.Entry fitting = known.stream().filter(entry -> state.equals(entry.metadata().get(ADDED))).findFirst().orElse(null);
			return new Job(mod, jar, libraries, own, copied, configs, access, key, known, additions, fitting);
		}

		Job knowing(List<TranslationCache.Entry> entries) {
			return new Job(mod, jar, libraries, own, copied, configs, access, key, entries,
					entries.isEmpty() ? null : Translator.additions(entries.get(0)), null);
		}

		Job adding(Map<String, List<String>> found) {
			return new Job(mod, jar, libraries, own, copied, configs, access, key, known, found, null);
		}
	}

	private record Prepared(Job job, ClassTweaks tweaks, List<String> broken, List<String> notes) {
	}

	/**
	 * @param reads    the classes of other mods it looked at, there or not, each with its hash
	 * @param changed  the classes that go before the mod's own
	 * @param size     about how many bytes it takes, with the members of the mod's classes
	 */
	private record Checked(Prepared prepared, List<String> broken, Verdict found, Map<String, String> reads, Map<String, byte[]> changed, long size) {
	}

	/**
	 * What a mod does to the game, which each mod's checks need of every other.
	 *
	 * @param configs the mixin configs it was found with
	 * @param own     as in {@link Job}
	 * @param access  the hashes of its access transformers
	 * @param targets the classes its mixins go into that aren't the game's, there or not, each with its hash
	 * @param entry   the one that holds what the access transformers open
	 */
	private record Effects(List<MixinConfig> configs, List<String> own, List<String> access, Map<String, List<String>> additions, Map<String, String> targets,
			TranslationCache.Entry entry) {
		ClassTweaks tweaks() throws IOException {
			return ClassTweaks.read(Files.readString(entry.file(TWEAKS)));
		}
	}

	private interface OnEach<S, O, T> {
		T of(S shared, O one) throws IOException;
	}

	private final Platform platform;
	private final Seams seams;
	private final EnumTable enums;
	private final ChangedCalls calls;
	private final TranslationCache cache;
	private final KeyParts parts;
	private final boolean client;
	private final Fence fence;
	/** As it was the last time each mod was checked. */
	private final Map<ModJar, Effects> effects = new HashMap<>();
	/** How often this launch has translated: once more each time a mod turned out broken. */
	private int rounds;

	/** For a platform that has no extensible enums of the game and changes no calls in it. */
	public Translator(Platform platform, Seams seams, TranslationCache cache, KeyParts parts) {
		this(platform, seams, EnumTable.EMPTY, ChangedCalls.EMPTY, cache, parts);
	}

	/**
	 * @param enums the game's enums that mods may add constants to
	 * @param calls the calls in the game that mods' mixins know with other arguments
	 */
	public Translator(Platform platform, Seams seams, EnumTable enums, ChangedCalls calls, TranslationCache cache, KeyParts parts) {
		this(platform, seams, enums, calls, cache, parts, Fence.Limits.DEFAULT);
	}

	Translator(Platform platform, Seams seams, TranslationCache cache, KeyParts parts, Fence.Limits limits) {
		this(platform, seams, EnumTable.EMPTY, ChangedCalls.EMPTY, cache, parts, limits);
	}

	Translator(Platform platform, Seams seams, EnumTable enums, ChangedCalls calls, TranslationCache cache, KeyParts parts, Fence.Limits limits) {
		this.enums = enums;
		this.calls = calls;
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
	 * @param checked   those of them whose results are needed; what the others do to the game is taken from the last time
	 *                  they were checked
	 * @param libraries the jars they bundle that are used
	 * @param jars      the jars of both, open
	 * @param loaded    the ids of all mods that will be there, which decides on mixin configs that ask for some
	 * @return the results of those checked, and of others that had to be checked as well; when some can't be used, only theirs
	 */
	public List<Translated> translate(List<ModJar> mods, List<ModJar> checked, List<Library> libraries, OpenJars jars, World given, Set<String> loaded)
			throws IOException {
		// One that ran out before and is there again is beside others now, which are not to blame for what was there then.
		fence.forget();
		mods.forEach(mod -> fence.forgive(mod.candidate().jar()));
		int round = rounds++;
		for (int tries = 1; ; tries++) {
			WatchedSource game = new WatchedSource(given.game());
			WatchedSource base = new WatchedSource(given.base());
			World world = new World(game, base, given.mods(), given.tweaks(), given.additions(), given.fabric(), given.packages());
			Map<ModJar, String> stamps = new HashMap<>();
			mods.forEach(mod -> stamps.put(mod, stamp(mod, libraries)));
			// Beside a jar that is no longer the one that was found the others can't be checked: some may use its classes.
			List<Translated> results = replaced(mods, mod -> isAsFound(mod, libraries, jars));
			if (results.isEmpty()) {
				List<Translated> touched = new ArrayList<>();
				results = translate(mods, new HashSet<>(checked), libraries, jars, world, loaded, round, () -> {
					game.check();
					base.check();
					touched.addAll(replaced(mods, mod -> stamp(mod, libraries).equals(stamps.get(mod))));
					return touched.isEmpty();
				});
				if (!touched.isEmpty()) {
					// It may have been written over and be the same again by now, or only have got a link or other rights.
					if (tries < MAX_TRIES) continue;
					results = touched;
				}
			}
			return results;
		}
	}

	private static List<Translated> replaced(List<ModJar> mods, Predicate<ModJar> isAsBefore) {
		return mods.stream().filter(isAsBefore.negate()).map(Translated::replaced).toList();
	}

	/** The libraries' too: a result is kept under what their jars hold as well. */
	private static String stamp(ModJar mod, List<Library> libraries) {
		StringBuilder stamps = new StringBuilder();
		try {
			stamps.append(TranslationCache.stamp(mod.path()));
			for (Path library : bundledBy(mod, libraries)) stamps.append('\n').append(TranslationCache.stamp(library));
		} catch (IOException e) {
			return "";
		}
		return stamps.toString();
	}

	private static List<Path> bundledBy(ModJar mod, List<Library> libraries) {
		return libraries.stream().filter(library -> mod.candidate().equals(library.parent())).map(Library::path).toList();
	}

	private boolean isAsFound(ModJar mod, List<Library> libraries, OpenJars jars) {
		if (jars.get(mod.path()) == null) return false;
		for (Path library : bundledBy(mod, libraries)) {
			if (jars.get(library) == null || !cache.isStill(library, TranslationCache.nestedSha(library))) return false;
		}
		if (!mod.path().equals(mod.found()) && !cache.isStill(mod.path(), TranslationCache.nestedSha(mod.path()))) return false;
		return cache.isStill(mod.found(), mod.sha256());
	}

	private interface Reads {
		/**
		 * @return whether all jars are as they were when the reading began; if not, no result may be used
		 * @throws IOException when something else could not be read that a result may depend on
		 */
		boolean areGood() throws IOException;
	}

	/** @return nothing when what was read may not be used */
	private List<Translated> translate(List<ModJar> all, Set<ModJar> checked, List<Library> libraries, OpenJars jars, World world, Set<String> loaded,
			int round, Reads reads) throws IOException {
		Map<String, String> hashes = hashes(platform, world);
		Map<ModJar, String> refused = new HashMap<>();
		fence.restart();
		Map<ModJar, List<MixinConfig>> applied = new HashMap<>();
		for (ModJar mod : all) applied.put(mod, MixinConfigs.applied(mod.file(), loaded));
		// What each mod bundles, with the mixin configs of it that will be registered: another mod's file may shadow one.
		Map<Candidate, List<String>> own = libraries.stream().filter(library -> library.parent() != null).collect(Collectors.groupingBy(Library::parent,
				Collectors.mapping(library -> TranslationCache.nestedSha(library.path()) + library.shadowed() + library.mixes(), Collectors.toList())));
		List<Effects> others = new ArrayList<>();
		List<ModJar> mods = new ArrayList<>();
		for (ModJar mod : all) {
			Effects known = checked.contains(mod) ? null : effects.get(mod);
			if (known != null && known.configs().equals(applied.get(mod)) && known.own().equals(own.getOrDefault(mod.candidate(), List.of()))
					&& isAsIn(known.targets(), world, hashes)) others.add(known);
			else mods.add(mod);
		}
		Map<Candidate, List<Verifier.Bundled>> bundled = new HashMap<>();
		Map<SafeArchive, Candidate> owners = new HashMap<>();
		Map<SafeArchive, String> files = new HashMap<>();
		for (Library library : libraries) {
			SafeArchive jar = jars.get(library.path());
			files.put(jar, TranslationCache.nestedSha(library.path()));
			if (library.parent() == null || jar == null) continue;
			bundled.computeIfAbsent(library.parent(), parent -> new ArrayList<>())
					.add(new Verifier.Bundled(jar, MixinConfigs.registered(library, jar)));
		}
		bundled.forEach((parent, some) -> some.forEach(library -> owners.putIfAbsent(library.jar(), parent)));
		for (ModJar mod : all) {
			owners.put(jars.get(mod.path()), mod.candidate());
			files.put(jars.get(mod.path()), mod.content());
		}

		List<Surroundings> surroundings = fenced(mods, mod -> mod, () -> null, (none, mod) -> {
			List<String> access = accessTransformers(mod, jars.get(mod.path())).texts().stream().map(Hashing::sha256).toList();
			List<SafeArchive> with = Stream.concat(Stream.of(jars.get(mod.path())),
					bundled.getOrDefault(mod.candidate(), List.of()).stream().map(Verifier.Bundled::jar)).toList();
			Set<Candidate> copied = new HashSet<>();
			String contested = contested(with, jars, files, world, hashes, from -> copied.add(owners.get(from)));
			copied.remove(mod.candidate());
			copied.remove(null); // a language, or a library that no mod brings
			return new Surroundings(access, contested, copied);
		}, one -> size(one.access()) + (long) TEXT * one.copied().size(), refused);
		if (!refused.isEmpty()) return without(mods, refused);
		String opened = Hashing.sha256(Stream.concat(surroundings.stream().map(Surroundings::access), others.stream().map(Effects::access))
				.flatMap(List::stream).sorted().collect(Collectors.joining("\n")));

		List<Job> jobs = new ArrayList<>();
		for (int i = 0; i < mods.size(); i++) {
			ModJar mod = mods.get(i);
			List<MixinConfig> configs = applied.get(mod);
			List<String> its = own.getOrDefault(mod.candidate(), List.of());
			String key = Hashing.sha256(String.join("\n", FORMAT, parts.text(), mod.content(), opened, configs.toString(), its.toString(),
					surroundings.get(i).contested()));
			jobs.add(new Job(mod, jars.get(mod.path()), bundled.getOrDefault(mod.candidate(), List.of()), its, surroundings.get(i).copied(), configs,
					surroundings.get(i).access(), TranslationCache.entryName(FabricMetadata.fabricId(mod.file().first().id()), key), List.of(), null, null));
		}
		List<Job> looked = fenced(jobs, Job::mod, () -> null, (none, job) -> job.knowing(known(job.key(), round, world, hashes)),
				job -> job.additions() == null ? 0 : size(job.additions()), refused);
		if (!refused.isEmpty()) return without(mods, refused);
		for (int i = 0; i < jobs.size(); i++) jobs.set(i, looked.get(i));

		List<Map<String, List<String>>> found = fenced(jobs.stream().filter(job -> job.additions() == null).toList(), Job::mod,
				() -> verifier(world, world.tweaks(), world.additions()), (verifier, job) -> verifier.additions(job.jar(), job.libraries(), job.configs()),
				Translator::size, refused);
		if (!refused.isEmpty()) return without(mods, refused);
		Iterator<Map<String, List<String>>> next = found.iterator();
		jobs.replaceAll(job -> job.additions() == null ? job.adding(next.next()) : job);
		Map<ModJar, Map<String, List<String>>> byMod = new LinkedHashMap<>();
		for (ModJar mod : all) {
			if (effects.containsKey(mod)) byMod.put(mod, effects.get(mod).additions());
		}
		jobs.forEach(job -> byMod.put(job.mod(), job.additions()));
		Set<String> excessive = givingTooManyInterfaces(
				byMod.entrySet().stream().map(one -> Map.entry(one.getKey().candidate().jar(), one.getValue())).toList());
		mods.stream().filter(mod -> excessive.contains(mod.candidate().jar()))
				.forEach(mod -> refused.put(mod, TOO_MANY_INTERFACES));
		if (!refused.isEmpty()) return without(mods, refused);
		// Any mod may use what another's mixins add to the game, so a result holds only as long as all of that is the same.
		Map<String, List<String>> added = new TreeMap<>();
		world.additions().forEach((target, members) -> added.put(target, new ArrayList<>(members)));
		Stream.concat(jobs.stream().map(Job::additions), others.stream().map(Effects::additions)).forEach(one -> one.forEach((target, members) ->
				added.computeIfAbsent(target, key -> new ArrayList<>()).addAll(members)));
		added.values().removeIf(List::isEmpty);
		added.replaceAll((target, members) -> members.stream().distinct().sorted().toList());
		String state = state(added, world.tweaks(), platform.namespace());
		jobs.replaceAll(job -> job.in(state));
		// It counts for what it did when it was made, or a jar could be refused at one launch and not at the next.
		fenced(jobs.stream().filter(job -> job.cached() != null).toList(), Job::mod, () -> null, (none, job) -> job.cached(),
				entry -> Long.parseLong(String.valueOf(entry.metadata().get(SIZE))), refused);
		if (!refused.isEmpty()) return without(mods, refused);
		Map<ModJar, Translated> results = new HashMap<>();
		for (Job job : jobs) {
			if (job.cached() == null) continue;
			results.put(job.mod(), result(job, job.cached(), true));
			effects.put(job.mod(), effects(job, job.cached(), world, hashes));
		}
		if (results.size() == jobs.size()) return mods.stream().map(results::get).toList();

		// Each mod's checks need what every mod opens in the game.
		ClassTweaks tweaks = new ClassTweaks();
		tweaks.addAll(world.tweaks());
		for (Effects one : others) tweaks.addAll(one.tweaks());
		for (Job job : jobs) {
			if (job.cached() != null) tweaks.addAll(effects.get(job.mod()).tweaks());
		}
		List<Job> open = jobs.stream().filter(job -> job.cached() == null).toList();
		List<Prepared> prepared = fenced(open, Job::mod, () -> new ClassIndex(world.game()), (game, job) -> prepare(job, game),
				Translator::size, refused);
		if (!refused.isEmpty()) return without(mods, refused);
		prepared.forEach(one -> tweaks.addAll(one.tweaks()));
		Map<Job, Prepared> byJob = new IdentityHashMap<>();
		prepared.forEach(one -> byJob.put(one.job(), one));
		List<Checked> done = fenced(open, Job::mod, () -> verifier(world, tweaks, added),
				(verifier, job) -> check(byJob.get(job), verifier, new TypeChecks(platform.typeChecks()), new MovedPoints(calls), world, hashes), Checked::size, refused).stream().filter(Objects::nonNull).toList();
		// Its size is counted already. For a large one it takes long, as reading it does at the next launch.
		List<TranslationCache.Draft> drafts = fenced(done, one -> one.prepared().job().mod(), () -> null, (none, one) -> draft(one, state), draft -> 0, refused);
		if (!reads.areGood()) return List.of();
		// Only when all are checked: what one jar's checks read of another may turn out to be wrong until then.
		for (int i = 0; i < done.size(); i++) {
			if (drafts.get(i) == null) continue;
			Job job = done.get(i).prepared().job();
			TranslationCache.Entry entry = cache.store(inRound(job.key(), round), drafts.get(i));
			results.put(job.mod(), result(job, entry, false));
			effects.put(job.mod(), effects(job, entry, world, hashes));
		}
		without(mods, refused).forEach(one -> results.put(one.mod(), one));
		return mods.stream().map(results::get).toList();
	}

	/**
	 * The names of the jars in the mods folder that go past the limits.
	 *
	 * @param additions what the mixins of each mod or library add, with the name of its jar in the mods folder
	 */
	static Set<String> givingTooManyInterfaces(List<Map.Entry<String, Map<String, List<String>>>> additions) {
		Set<String> excessive = new HashSet<>();
		Map<String, Map<String, Integer>> counts = new HashMap<>();
		Map<String, Long> lengths = new HashMap<>();
		additions.forEach(one -> {
			String jar = one.getKey();
			one.getValue().forEach((target, entries) -> {
				List<String> interfaces = entries.stream().filter(ClassIndex::isInterface).toList();
				if (interfaces.isEmpty()) return;
				int count = counts.computeIfAbsent(jar, name -> new HashMap<>()).merge(target, interfaces.size(), Integer::sum);
				long length = lengths.merge(jar, interfaces.stream().mapToLong(name -> TEXT + name.length()).sum(), Long::sum);
				if (count > MAX_INTERFACES_EACH || length > MAX_INTERFACES) excessive.add(jar);
			});
		});
		return excessive;
	}

	private static Effects effects(Job job, TranslationCache.Entry entry, World world, Map<String, String> hashes) {
		// What a mixin adds depends on its target, and is nothing where that isn't there.
		Map<String, String> targets = new HashMap<>();
		for (String target : job.additions().keySet()) {
			if (!inBase(world, target)) targets.put(target, hash(world, target, hashes));
		}
		return new Effects(job.configs(), job.own(), job.access(), job.additions(), targets, entry);
	}

	private Verifier verifier(World world, ClassTweaks tweaks, Map<String, List<String>> additions) {
		return new Verifier(platform, seams, enums, new ClassIndex(world.game().or(world.base()).or(world.mods()), tweaks, additions), world.packages(), client);
	}

	/**
	 * Works on each behind the {@link Fence}.
	 *
	 * @param size    about how many bytes a result takes
	 * @param refused gets the mods that took too much, whose results are null
	 */
	private <S, O, T> List<T> fenced(List<O> all, Function<O, ModJar> mod, Supplier<S> shared, OnEach<S, O, T> work, ToLongFunction<T> size,
			Map<ModJar, String> refused) throws IOException {
		List<Fence.Outcome<T>> outcomes = fence.run(all.stream().map(one -> mod.apply(one).candidate().jar()).toList(), shared,
				(common, i) -> work.of(common, all.get(i)), size);
		List<T> values = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			if (outcomes.get(i).problem() != null) refused.put(mod.apply(all.get(i)), outcomes.get(i).problem());
			values.add(outcomes.get(i).value());
		}
		return values;
	}

	/** About how many bytes texts, and maps and lists of them, take: at least as many as in an entry's record. */
	static long size(Object value) {
		if (value instanceof Map<?, ?> map) return map.entrySet().stream().mapToLong(one -> size(one.getKey()) + size(one.getValue())).sum();
		if (value instanceof Collection<?> all) return TEXT + all.stream().mapToLong(Translator::size).sum();
		return TEXT + (value instanceof String text ? Json.length(text) : 0);
	}

	private static long size(Prepared one) {
		return size(one.tweaks().lines()) + size(one.broken()) + size(one.notes());
	}

	/** What the cache has for a mod among its present neighbours, the latest first. Each round has other ones, so each keeps an entry of its own. */
	private List<TranslationCache.Entry> known(String name, int round, World world, Map<String, String> hashes) {
		List<TranslationCache.Entry> known = new ArrayList<>();
		for (int i = round; i >= 0; i--) {
			TranslationCache.Entry entry = cache.lookup(inRound(name, i), TWEAKS).orElse(null);
			if (entry == null || !unchanged(entry, world, hashes)) continue;
			Map<String, Object> rest = new HashMap<>(entry.metadata());
			rest.remove("reads");
			known.add(new TranslationCache.Entry(entry.dir(), rest));
		}
		return known;
	}

	/**
	 * Those that were refused. A jar that ran out goes with all its mods: those of which the cache has a result would be
	 * there at a later launch, and not at the first.
	 */
	private List<Translated> without(List<ModJar> mods, Map<ModJar, String> refused) {
		List<Translated> without = new ArrayList<>();
		for (ModJar mod : mods) {
			String jar = mod.candidate().jar();
			String reason = refused.getOrDefault(mod, fence.refusal(jar));
			if (reason != null) without.add(new Translated(mod, reason, fence.refusal(jar) != null, fence.isRefusedForGood(jar)));
		}
		return without;
	}

	/**
	 * The hash of those classes in a mod's jars of which another mod may have a copy, each with the copy that will be used.
	 * There are hardly ever any. A copy in another jar goes by the hash of that jar: it may be too large to read it here. One
	 * in a jar that has none here, as a language's overlay, goes by its own.
	 *
	 * @param files  the hash of each jar
	 * @param others is told the jar a class is taken from that isn't the same as the mod's own
	 */
	private static String contested(List<SafeArchive> own, OpenJars jars, Map<SafeArchive, String> files, World world, Map<String, String> hashes,
			Consumer<SafeArchive> others) throws IOException {
		Map<String, String> contested = new TreeMap<>();
		Map<String, Boolean> inFabric = new HashMap<>();
		for (SafeArchive jar : own) {
			for (String entry : jar.classEntryNames()) {
				Fence.check();
				String name = entry.substring(0, entry.length() - ".class".length());
				String folder = name.substring(0, Math.max(0, name.lastIndexOf('/')));
				SafeArchive from = jars.from(name);
				boolean inFabricToo = inFabric.computeIfAbsent(folder, one -> one.isEmpty() || world.fabric().test(one.replace('/', '.')));
				if (from == jar && !inFabricToo) continue;
				String used = inFabricToo ? hash(world, name, hashes) : null;
				contested.put(name, inFabricToo || !files.containsKey(from) ? hash(world, name, hashes) : files.get(from));
				if (from == jar || isSame(from, jar, entry)) continue;
				if (used == null || used.equals(hash(from, entry))) others.accept(from);
			}
		}
		return Hashing.sha256(contested.toString());
	}

	/** Reads no more of the other jar than of the mod's own. */
	private static boolean isSame(SafeArchive other, SafeArchive own, String entry) {
		return other.declaredSize(entry) == own.declaredSize(entry) && hash(other, entry).equals(hash(own, entry));
	}

	/** The hash of what is open in the game and added to it, taken piece by piece: together it may be very long. */
	static String state(Map<String, List<String>> added, ClassTweaks tweaks, String namespace) {
		MessageDigest digest = Hashing.sha256Digest();
		added.forEach((target, members) -> {
			add(digest, target);
			digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(members.size()).flip());
			members.forEach(member -> add(digest, member));
		});
		digest.update(tweaks.write(namespace).getBytes(StandardCharsets.UTF_8));
		return HexFormat.of().formatHex(digest.digest());
	}

	/** With its length, and each character as it is: a name in a class file may hold line breaks and halves of characters. */
	private static void add(MessageDigest digest, String text) {
		ByteBuffer bytes = ByteBuffer.allocate(Integer.BYTES + Character.BYTES * text.length()).putInt(text.length());
		for (int i = 0; i < text.length(); i++) bytes.putChar(text.charAt(i));
		digest.update(bytes.flip());
	}

	static String inRound(String name, int round) {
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
		Access access = accessTransformers(job.mod(), job.jar());
		List<String> broken = new ArrayList<>(access.problems());
		List<String> notes = new ArrayList<>();
		for (String text : access.texts()) {
			try {
				AccessTransformer.parse(text).convert(game, platform::isTweakable, tweaks, notes);
			} catch (MetadataException e) {
				broken.add(e.getMessage());
			}
		}
		return new Prepared(job, tweaks, broken, notes);
	}

	private static Checked check(Prepared one, Verifier verifier, TypeChecks checks, MovedPoints points, World world, Map<String, String> hashes)
			throws IOException {
		Job job = one.job();
		Map<String, String> reads = new ConcurrentHashMap<>();
		AtomicLong length = new AtomicLong();
		AtomicLong members = new AtomicLong();
		Verdict found = verifier.verify(job.jar(), job.mod().file(), job.libraries(), job.configs(), noting(world, hashes, reads, length),
				members::addAndGet, checks, points);
		Map<String, byte[]> changed = checks.answered(job.jar(), points.moved());
		long copies = changed.values().stream().mapToLong(copy -> copy.length).sum();
		List<String> broken = new ArrayList<>(one.broken());
		broken.addAll(found.broken());
		if (length.get() > MAX_READS) broken.add(TOO_MANY_READS);
		return new Checked(one, broken, found, reads, changed, members.get() + copies + size(reads) + size(broken) + size(found.unproven()));
	}

	/**
	 * Is told the classes outside a jar that a result depends on, and keeps those of other mods, there or not.
	 *
	 * @param reads  gets each with its hash
	 * @param length gets the characters of their names; past {@link #MAX_READS} no more are kept
	 */
	static Consumer<String> noting(World world, Map<String, String> hashes, Map<String, String> reads, AtomicLong length) {
		return type -> {
			if (type.startsWith("java/") || reads.containsKey(type) || length.get() > MAX_READS) return;
			if (!inBase(world, type) && reads.put(type, hash(world, type, hashes)) == null) length.addAndGet(type.length());
		};
	}

	private TranslationCache.Draft draft(Checked one, String state) throws IOException {
		Prepared prepared = one.prepared();
		Job job = prepared.job();
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("broken", one.broken());
		metadata.put("unproven", one.found().unproven());
		metadata.put("notes", prepared.notes());
		metadata.put("triggers", one.found().triggers().stream().sorted().toList());
		metadata.put("reads", new TreeMap<>(one.reads()));
		metadata.put("additions", new TreeMap<>(job.additions()));
		metadata.put(ADDED, state);
		metadata.put(SIZE, String.valueOf(size(prepared) + one.size()));
		byte[] text = prepared.tweaks().write(platform.namespace()).getBytes(StandardCharsets.UTF_8);
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put(TWEAKS, text);
		if (!prepared.tweaks().isEmpty() || !one.changed().isEmpty()) {
			Map<String, byte[]> beside = new TreeMap<>(one.changed());
			beside.put(tweakerPath(job.mod()), text);
			ByteArrayOutputStream jar = new ByteArrayOutputStream();
			DeterministicJarWriter.write(jar, beside);
			files.put(OVERLAY, jar.toByteArray());
		}
		return TranslationCache.draft(files, metadata);
	}

	private static String tweakerPath(ModJar mod) {
		return FOLDER + FabricMetadata.fabricId(mod.file().first().id()) + ".classtweaker";
	}

	private static Translated result(Job job, TranslationCache.Entry entry, boolean fromCache) {
		boolean overlay = entry.has(OVERLAY);
		return new Translated(job.mod(), overlay ? entry.file(OVERLAY) : null, overlay ? tweakerPath(job.mod()) : null,
				new Verdict(strings(entry, "broken"), strings(entry, "unproven"), Set.copyOf(strings(entry, "triggers"))), fromCache, job.copied(), false, false);
	}

	private static List<String> strings(TranslationCache.Entry entry, String key) {
		return strings(entry.metadata().get(key));
	}

	static List<String> strings(Object value) {
		return value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
	}

	private static Map<String, List<String>> additions(TranslationCache.Entry entry) {
		return lists(entry.metadata().get("additions"));
	}

	/** A record's map of lists of texts. */
	static Map<String, List<String>> lists(Object value) {
		Map<String, List<String>> lists = new HashMap<>();
		if (value instanceof Map<?, ?> all) all.forEach((key, texts) -> lists.put(String.valueOf(key), strings(texts)));
		return lists;
	}

	static boolean unchanged(TranslationCache.Entry entry, World world, Map<String, String> hashes) {
		if (!(entry.metadata().get("reads") instanceof Map<?, ?> reads)) return false;
		return isAsIn(reads, world, hashes);
	}

	private static boolean isAsIn(Map<?, ?> known, World world, Map<String, String> hashes) {
		return known.entrySet().stream().allMatch(one -> hash(world, String.valueOf(one.getKey()), hashes).equals(one.getValue()));
	}

	private static boolean inBase(World world, String name) {
		try {
			return world.game().contains(name) || world.base().contains(name);
		} catch (IOException e) {
			return false;
		}
	}

	private static String hash(SafeArchive jar, String entry) {
		try {
			return Hashing.sha256(jar.read(entry));
		} catch (IOException e) {
			return "unreadable";
		}
	}

	/**
	 * What is known of other mods' classes before any was read. A class that was left out of its jar says so where no mod has
	 * it: its absence counts for nothing, and another jar may lack it altogether.
	 */
	static Map<String, String> hashes(Platform platform, World world) {
		Map<String, String> hashes = new ConcurrentHashMap<>();
		for (String name : platform.leftOut()) {
			try {
				if (!world.mods().contains(name)) hashes.put(name, "left out");
			} catch (IOException e) {
				// Whoever reads it says so.
			}
		}
		return hashes;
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
