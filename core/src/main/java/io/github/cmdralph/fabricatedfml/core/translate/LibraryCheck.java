package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.WatchedSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;

/**
 * Looks at the libraries that no mod brings, which no mod's check covers: the seams they need, the mixin configs of theirs
 * that can't be applied, and what the others add to classes. As for mods, what all of them add is there when each is
 * checked. A result is kept in the cache as a mod's is, with the classes of others that were looked at.
 */
public final class LibraryCheck {
	/** Of what is kept of a library. */
	private static final String FORMAT = "2";
	/** How many configs a warning names: a crafted library can list thousands. */
	private static final int NAMED = 3;
	/**
	 * How often the libraries are looked at until what only configs that are left out, and libraries that are refused, add
	 * counts for nothing. Only a crafted chain of configs takes more, and each look at it costs the others time too.
	 */
	private static final int MAX_LOOKS = 3;

	private final Platform platform;
	private final Seams seams;
	private final TranslationCache cache;
	private final KeyParts parts;
	private final Fence fence;
	/** How often this launch has looked: each time beside other mods, maybe, which have entries of their own. */
	private int rounds;

	/**
	 * What became of a library.
	 *
	 * @param leftOut   the mixin configs that can't be applied, each with why
	 * @param additions what the mixins of its other configs add to classes
	 * @param problem   why it couldn't be looked at, and then none of its configs is used; null when it could
	 */
	public record Checked(Path path, Set<String> triggers, Map<String, List<String>> leftOut, Map<String, List<String>> additions, String problem) {
		private static Checked failed(Path path, String problem) {
			return new Checked(path, Set.of(), Map.of(), Map.of(), problem);
		}

		private boolean uses(String config) {
			return problem == null && !leftOut.containsKey(config);
		}

		/** What the player is to be told of it. */
		public List<String> warnings(String source, String platform) {
			String library = "the library " + Lines.clean(source, 200);
			if (problem != null) {
				return List.of("Of " + library + " nothing is known: " + problem + ". Its mixins are left out, and what it needs of " + platform
						+ " may be missing");
			}
			if (leftOut.isEmpty()) return List.of();
			Map<String, List<String>> sorted = new TreeMap<>(leftOut);
			boolean one = sorted.size() == 1;
			return List.of((one ? "The mixin config " : "The mixin configs ") + named(List.copyOf(sorted.keySet())) + " of " + library
					+ (one ? " is left out, as it" : " are left out, as they") + " can't be applied: "
					+ Verdict.shorten(sorted.values().stream().flatMap(List::stream).toList()));
		}
	}

	/**
	 * Which mixin configs of the libraries are registered.
	 *
	 * @param shadowed by library, those of its configs that aren't, as another file of their name comes before its own on
	 *                 the class path
	 */
	public record Registration(List<String> configs, Map<Path, List<String>> shadowed) {
		/** What the player is to be told of a library's shadowed configs. */
		public static String warning(String source, List<String> names) {
			boolean one = names.size() == 1;
			return (one ? "The mixin config " : "The mixin configs ") + named(names) + " of the library " + Lines.clean(source, 200)
					+ (one ? " is left out, as a file of that name in a mod or an earlier library is the one that would be read"
							: " are left out, as files of those names in mods or earlier libraries are the ones that would be read");
		}
	}

	/** A few of the names, and how many others there are. */
	private static String named(List<String> names) {
		String shown = names.stream().limit(NAMED).map(name -> Lines.clean(name, 100)).collect(Collectors.joining(", "));
		int others = names.size() - NAMED;
		return others <= 0 ? shown : shown + " and " + others + (others == 1 ? " other" : " others");
	}

	/**
	 * What one of the two looks at a library gave.
	 *
	 * @param draft what is to be kept of it; null where the cache has it, or nothing may be
	 * @param entry the name to keep it under
	 */
	private record Found<T>(T value, TranslationCache.Draft draft, String entry, long size) {
	}

	/**
	 * What the mixin configs of a library would add to classes, whether or not they can be applied.
	 *
	 * @param byConfig  what each adds, by target
	 * @param contested the hash of {@link #contested}
	 */
	private record Offers(Map<String, Map<String, List<String>>> byConfig, String contested) {
	}

	/** @param parts the translator's, with what tells the game */
	public LibraryCheck(Platform platform, Seams seams, TranslationCache cache, KeyParts parts) {
		this(platform, seams, cache, parts, Fence.Limits.DEFAULT);
	}

	LibraryCheck(Platform platform, Seams seams, TranslationCache cache, KeyParts parts, Fence.Limits limits) {
		this.platform = platform;
		this.seams = seams;
		this.cache = cache;
		this.parts = parts;
		this.fence = new Fence(limits);
	}

	/**
	 * Looks at those of the libraries that no mod brings, but not at the mixin configs of theirs that are shadowed: what
	 * those would add or need counts for nothing. Whatever in one takes too much time or memory costs only the jar
	 * in the mods folder that brings it.
	 *
	 * @param libraries all that are used, as {@link #shadowing} gives them
	 * @param owner     the name of the jar in the mods folder that brings one
	 * @param jars      the libraries, open
	 * @param world     what they are checked against: the game, the platform, the Fabric mods and the jars of all others
	 */
	public List<Checked> check(List<Library> libraries, Function<Path, String> owner, OpenJars jars, World world) throws IOException {
		int round = rounds++;
		List<Library> alone = libraries.stream().filter(library -> library.parent() == null).toList();
		if (alone.isEmpty()) return List.of();
		List<Path> paths = alone.stream().map(Library::path).toList();
		List<String> owners = paths.stream().map(owner).toList();
		WatchedSource game = new WatchedSource(world.game());
		WatchedSource base = new WatchedSource(world.base());
		World watched = new World(game, base, world.mods(), world.tweaks(), world.additions(), world.fabric(), world.packages());
		String without = state(watched);
		Map<String, String> hashes = Translator.hashes(platform, world);
		fence.restart();
		List<Fence.Outcome<Found<Offers>>> offered = fence.run(owners, () -> index(watched),
				(index, i) -> offers(alone.get(i), without, round, jars, index, watched, hashes), Found::size);
		List<Set<String>> dropped = paths.stream().<Set<String>>map(path -> new HashSet<>()).toList();
		for (int looks = 1;; looks++) {
			World added = watched.adding(additions(offered, dropped));
			String state = state(added);
			List<Fence.Outcome<Found<Checked>>> looked = fence.run(owners, () -> verifier(added),
					(verifier, i) -> look(alone.get(i), offered.get(i), state, round, jars, verifier, added, hashes), Found::size);
			// What a disk that failed once gave must not be kept.
			game.check();
			base.check();
			store(paths, offered, round);
			store(paths, looked, round);
			Set<String> excessive = excessive(owners, looked);
			if (!drop(owners, excessive, offered, looked, dropped) || looks == MAX_LOOKS) return checked(paths, owners, excessive, looked);
		}
	}

	/** Keeps what was found out, but not of a library that is no longer the one whose hash it would be kept under. */
	private <T> void store(List<Path> paths, List<Fence.Outcome<Found<T>>> outcomes, int round) throws IOException {
		for (int i = 0; i < paths.size(); i++) {
			Found<T> one = outcomes.get(i).value();
			if (one == null || one.draft() == null || !cache.isStill(paths.get(i), TranslationCache.nestedSha(paths.get(i)))) continue;
			cache.store(Translator.inRound(one.entry(), round), one.draft());
		}
	}

	/** What the configs add, without those that are dropped. */
	private static List<Map<String, List<String>>> additions(List<Fence.Outcome<Found<Offers>>> offered, List<Set<String>> dropped) {
		List<Map<String, List<String>>> additions = new ArrayList<>();
		for (int i = 0; i < offered.size(); i++) {
			if (offered.get(i).value() == null) continue;
			Set<String> without = dropped.get(i);
			offered.get(i).value().value().byConfig().forEach((config, added) -> {
				if (!without.contains(config)) additions.add(added);
			});
		}
		return additions;
	}

	/** The jars in the mods folder whose libraries go past the limit on interfaces. */
	private static Set<String> excessive(List<String> owners, List<Fence.Outcome<Found<Checked>>> looked) {
		List<Map.Entry<String, Map<String, List<String>>>> additions = new ArrayList<>();
		for (int i = 0; i < looked.size(); i++) {
			Found<Checked> one = looked.get(i).value();
			if (one != null) additions.add(Map.entry(owners.get(i), one.value().additions()));
		}
		return Translator.givingTooManyInterfaces(additions);
	}

	/**
	 * Drops the configs that turned out to be left out, those of a refused library among them.
	 *
	 * @return whether one of them added something, so that all has to be looked at again
	 */
	private static boolean drop(List<String> owners, Set<String> excessive, List<Fence.Outcome<Found<Offers>>> offered,
			List<Fence.Outcome<Found<Checked>>> looked, List<Set<String>> dropped) {
		boolean more = false;
		for (int i = 0; i < looked.size(); i++) {
			if (offered.get(i).value() == null) continue;
			Map<String, Map<String, List<String>>> byConfig = offered.get(i).value().value().byConfig();
			Found<Checked> one = looked.get(i).value();
			boolean refused = one == null || one.value().problem() != null || excessive.contains(owners.get(i));
			for (String config : refused ? byConfig.keySet() : one.value().leftOut().keySet()) {
				if (dropped.get(i).add(config) && !byConfig.getOrDefault(config, Map.of()).isEmpty()) more = true;
			}
		}
		return more;
	}

	/** What was found, without what goes past the limit on interfaces. */
	private static List<Checked> checked(List<Path> paths, List<String> owners, Set<String> excessive,
			List<Fence.Outcome<Found<Checked>>> looked) {
		List<Checked> checked = new ArrayList<>();
		for (int i = 0; i < paths.size(); i++) {
			Found<Checked> one = looked.get(i).value();
			String problem = one == null ? looked.get(i).problem() : excessive.contains(owners.get(i)) ? Translator.TOO_MANY_INTERFACES : null;
			checked.add(problem != null ? Checked.failed(paths.get(i), problem) : one.value());
		}
		return checked;
	}

	/** A library's jar is stored under its hash, and all else that can change what is found of it goes with that. */
	private String entryName(String kind, Library library, String state, String contested) {
		return TranslationCache.entryName(kind, Hashing.sha256(String.join("\n", FORMAT, parts.text(), TranslationCache.nestedSha(library.path()),
				library.shadowed().toString() + library.mixes(), state, contested)));
	}

	/**
	 * The hash of the classes of which a library has a copy that isn't the one used, each with the one that is: the checks
	 * read the one in use, so what they find holds for that one only. As for a mod, there are hardly ever any.
	 */
	private static String contested(SafeArchive library, OpenJars jars, World world, Map<String, String> hashes) {
		Map<String, String> contested = new TreeMap<>();
		Consumer<String> used = Translator.noting(world, hashes, contested, new AtomicLong());
		Map<String, Boolean> inFabric = new HashMap<>();
		for (String entry : library.classEntryNames()) {
			Fence.check();
			String name = entry.substring(0, entry.length() - ".class".length());
			String folder = name.substring(0, Math.max(0, name.lastIndexOf('/')));
			if (jars.from(name) == library
					&& !inFabric.computeIfAbsent(folder, one -> one.isEmpty() || world.fabric().test(one.replace('/', '.')))) continue;
			used.accept(name);
			byte[] own = read(library, entry);
			if (own != null && Hashing.sha256(own).equals(contested.get(name))) contested.remove(name);
		}
		return Hashing.sha256(contested.toString());
	}

	private static ClassIndex index(World world) {
		return new ClassIndex(world.game().or(world.base()).or(world.mods()), world.tweaks(), world.additions());
	}

	private Verifier verifier(World world, ClassIndex index) {
		return new Verifier(platform, seams, EnumTable.EMPTY, index, world.packages(), parts.client());
	}

	private Verifier verifier(World world) {
		return verifier(world, index(world));
	}

	/** The hash of what is opened in the game and added to it, however it is ordered. */
	private String state(World world) {
		Map<String, List<String>> added = new TreeMap<>();
		world.additions().forEach((target, members) -> added.put(target, members.stream().distinct().sorted().toList()));
		added.values().removeIf(List::isEmpty);
		return Translator.state(added, world.tweaks(), platform.namespace());
	}

	/** The entry the cache has for this round or an earlier one that still holds. */
	private Optional<TranslationCache.Entry> known(String name, int round, World world, Map<String, String> hashes) {
		for (int i = round; i >= 0; i--) {
			TranslationCache.Entry entry = cache.lookup(Translator.inRound(name, i)).orElse(null);
			if (entry != null && Translator.unchanged(entry, world, hashes)) return Optional.of(entry);
		}
		return Optional.empty();
	}

	/** @param state of the world without what the libraries add */
	private Found<Offers> offers(Library one, String state, int round, OpenJars jars, ClassIndex index, World world, Map<String, String> hashes) {
		SafeArchive library = jars.get(one.path());
		if (library == null) return new Found<>(new Offers(Map.of(), ""), null, null, 0);
		String contested = contested(library, jars, world, hashes);
		List<MixinConfig> configs = MixinConfigs.registered(one, library);
		if (configs.isEmpty()) return new Found<>(new Offers(Map.of(), contested), null, null, 0);
		String name = entryName("library-offers", one, state, contested);
		Optional<TranslationCache.Entry> entry = known(name, round, world, hashes);
		if (entry.isPresent()) {
			Offers offers = new Offers(byConfig(entry.get().metadata().get("offers")), contested);
			return new Found<>(offers, null, name, Translator.size(offers.byConfig()));
		}
		Map<String, String> reads = new ConcurrentHashMap<>();
		Consumer<String> outside = Translator.noting(world, hashes, reads, new AtomicLong());
		Verifier verifier = verifier(world, index.view(Map.of(), type -> {
			if (!library.contains(type + ".class")) outside.accept(type);
		}));
		Map<String, Map<String, List<String>>> byConfig = new LinkedHashMap<>();
		for (MixinConfig config : configs) {
			Map<String, List<String>> added = verifier.additions(library, List.of(), List.of(config));
			added.values().removeIf(List::isEmpty);
			byConfig.put(config.config(), added);
		}
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("offers", new TreeMap<>(byConfig));
		metadata.put("reads", new TreeMap<>(reads));
		return new Found<>(new Offers(byConfig, contested), TranslationCache.draft(Map.of(), metadata), name,
				Translator.size(byConfig) + Translator.size(reads));
	}

	private static Map<String, Map<String, List<String>>> byConfig(Object value) {
		Map<String, Map<String, List<String>>> byConfig = new LinkedHashMap<>();
		if (value instanceof Map<?, ?> all) all.forEach((config, added) -> byConfig.put(String.valueOf(config), Translator.lists(added)));
		return byConfig;
	}

	private Found<Checked> look(Library one, Fence.Outcome<Found<Offers>> offered, String state, int round, OpenJars jars, Verifier verifier,
			World world, Map<String, String> hashes) {
		Path path = one.path();
		if (offered.value() == null) return found(Checked.failed(path, offered.problem()), null, null, 0);
		SafeArchive library = jars.get(path);
		if (library == null) return found(Checked.failed(path, "it can't be opened"), null, null, 0);
		String name = entryName("library", one, state, offered.value().value().contested());
		Optional<TranslationCache.Entry> entry = known(name, round, world, hashes);
		if (entry.isPresent()) return found(cached(path, entry.get()), null, name, 0);
		Map<String, String> reads = new ConcurrentHashMap<>();
		AtomicLong length = new AtomicLong();
		AtomicLong members = new AtomicLong();
		Verifier.Looked looked = verifier.look(library, MixinConfigs.registered(one, library),
				Translator.noting(world, hashes, reads, length), members::addAndGet);
		// Kept too, or a jar that is refused for it would be looked into at every launch.
		Checked checked = length.get() > Translator.MAX_READS ? Checked.failed(path, Translator.TOO_MANY_READS)
				: new Checked(path, looked.triggers(), looked.leftOut(), looked.additions(), null);
		Map<String, Object> metadata = new LinkedHashMap<>();
		if (checked.problem() != null) metadata.put("problem", checked.problem());
		metadata.put("triggers", checked.triggers().stream().sorted().toList());
		metadata.put("leftOut", new TreeMap<>(checked.leftOut()));
		metadata.put("additions", new TreeMap<>(checked.additions()));
		metadata.put("reads", new TreeMap<>(reads));
		return found(checked, TranslationCache.draft(Map.of(), metadata), name, members.get() + Translator.size(reads));
	}

	/** @param more about how many bytes it holds besides the result */
	private static Found<Checked> found(Checked checked, TranslationCache.Draft draft, String entry, long more) {
		return new Found<>(checked, draft, entry,
				more + Translator.size(checked.triggers()) + Translator.size(checked.leftOut()) + Translator.size(checked.additions()));
	}

	private static Checked cached(Path path, TranslationCache.Entry entry) {
		Object problem = entry.metadata().get("problem");
		if (problem != null) return Checked.failed(path, String.valueOf(problem));
		return new Checked(path, Set.copyOf(Translator.strings(entry.metadata().get("triggers"))), Translator.lists(entry.metadata().get("leftOut")),
				Translator.lists(entry.metadata().get("additions")), null);
	}

	/**
	 * The libraries, each with those of its mixin configs that are left out because another file of their name comes before
	 * its own on the class path: Mixin asks the class path for a name, so that one would be read, a mod's or an earlier
	 * library's. This depends on names and files only, so it is known before anything is checked, and then what such a config
	 * would add or need counts for nothing.
	 *
	 * @param libraries in the order of the class path
	 * @param taken     the names of the configs that are registered already
	 * @param mods      the file of a name that the class path has in a mod, so before all libraries; null when no mod has one
	 */
	public static List<Library> shadowing(List<Library> libraries, OpenJars jars, Set<String> taken, Function<String, byte[]> mods) {
		List<Path> paths = libraries.stream().map(Library::path).toList();
		List<Library> all = new ArrayList<>();
		for (Library library : libraries) {
			SafeArchive jar = jars.get(library.path());
			Set<String> shadowed = new HashSet<>();
			for (MixinConfig config : jar == null ? List.<MixinConfig>of() : MixinConfigs.listed(library, jar)) {
				String name = config.config();
				byte[] first = mods.apply(name);
				// A taken name that no mod has a file of is one of the runtime library's.
				if (first == null && !taken.contains(name)) first = jars.file(name, paths);
				if (first == null || !Arrays.equals(first, read(jar, name))) shadowed.add(name);
			}
			all.add(new Library(library.path(), library.parent(), shadowed, library.mixes()));
		}
		return all;
	}

	/**
	 * The mixin configs to register for the libraries, those the mods bring included: not one that can't be applied, one that
	 * is {@link #shadowing shadowed}, nor a name that is taken. The first library with a name keeps it even where its config
	 * is left out.
	 *
	 * @param libraries as for {@link #shadowing}, and so are {@code taken} and {@code mods}
	 * @param checked   what {@link #check} found
	 */
	public static Registration registered(List<Library> libraries, List<Checked> checked, OpenJars jars, Set<String> taken,
			Function<String, byte[]> mods) {
		Map<Path, Checked> byPath = checked.stream().collect(Collectors.toMap(Checked::path, Function.identity()));
		Set<String> names = new HashSet<>(taken);
		List<String> configs = new ArrayList<>();
		Map<Path, List<String>> shadowed = new LinkedHashMap<>();
		for (Library library : shadowing(libraries, jars, taken, mods)) {
			SafeArchive jar = jars.get(library.path());
			if (jar == null) continue;
			Checked one = byPath.get(library.path());
			for (MixinConfig config : MixinConfigs.listed(library, jar)) {
				String name = config.config();
				boolean free = names.add(name);
				if (one != null && !one.uses(name)) continue; // what is told of the library says so
				if (library.shadowed().contains(name)) {
					shadowed.computeIfAbsent(library.path(), path -> new ArrayList<>()).add(name);
				} else if (free) {
					configs.add(name);
				}
			}
		}
		return new Registration(configs, shadowed);
	}

	/** As the class loader gives it; null for what can't be read. */
	private static byte[] read(SafeArchive jar, String name) {
		try {
			return jar.readFromClassPath(name);
		} catch (IOException e) {
			return null;
		}
	}
}
