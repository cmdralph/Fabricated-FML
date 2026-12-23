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
 * that can't be applied, and what the others add to classes. A result is kept in the cache as a mod's is, with the classes
 * of others that were looked at.
 */
public final class LibraryCheck {
	/** Of what is kept of a library. */
	private static final String FORMAT = "2";
	/** How many configs a warning names: a crafted library can list thousands. */
	private static final int NAMED = 3;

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
			return new TreeMap<>(leftOut).entrySet().stream().map(one -> "The mixin config " + Lines.clean(one.getKey(), 100) + " of " + library
					+ " is left out, as it can't be applied: " + Verdict.shorten(one.getValue())).toList();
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
	 * @param draft what is to be kept of it; null where the cache has it, or nothing may be
	 * @param entry the name to keep it under
	 */
	private record Found(Checked checked, TranslationCache.Draft draft, String entry, long size) {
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
	 * Looks at those of the libraries that no mod brings. Whatever in one takes too much time or memory costs only the jar
	 * in the mods folder that brings it.
	 *
	 * @param libraries all that are used
	 * @param owner     the name of the jar in the mods folder that brings one
	 * @param jars      the libraries, open
	 * @param world     what they are checked against: the game, the platform, the Fabric mods and the jars of all others
	 */
	public List<Checked> check(List<Library> libraries, Function<Path, String> owner, OpenJars jars, World world) throws IOException {
		int round = rounds++;
		List<Path> paths = libraries.stream().filter(library -> library.parent() == null).map(Library::path).toList();
		if (paths.isEmpty()) return List.of();
		List<String> owners = paths.stream().map(owner).toList();
		WatchedSource game = new WatchedSource(world.game());
		WatchedSource base = new WatchedSource(world.base());
		World watched = new World(game, base, world.mods(), world.tweaks(), world.additions(), world.fabric(), world.packages());
		String state = state(world);
		Map<String, String> hashes = new ConcurrentHashMap<>();
		fence.restart();
		List<Fence.Outcome<Found>> outcomes = fence.run(owners, () -> verifier(watched),
				(verifier, i) -> look(paths.get(i), state, round, jars, verifier, watched, hashes), Found::size);
		// What a disk that failed once gave must not be kept.
		game.check();
		base.check();
		return keep(paths, owners, outcomes, round);
	}

	/** Keeps what was found, and leaves out what goes past the limit on interfaces. */
	private List<Checked> keep(List<Path> paths, List<String> owners, List<Fence.Outcome<Found>> outcomes, int round) {
		List<Map.Entry<String, Map<String, List<String>>>> additions = new ArrayList<>();
		for (int i = 0; i < paths.size(); i++) {
			Found one = outcomes.get(i).value();
			if (one != null) additions.add(Map.entry(owners.get(i), one.checked().additions()));
		}
		Set<String> excessive = Translator.givingTooManyInterfaces(additions);
		List<Checked> checked = new ArrayList<>();
		for (int i = 0; i < paths.size(); i++) {
			Found one = outcomes.get(i).value();
			String problem = one == null ? outcomes.get(i).problem() : excessive.contains(owners.get(i)) ? Translator.TOO_MANY_INTERFACES : null;
			if (problem != null) {
				checked.add(Checked.failed(paths.get(i), problem));
				continue;
			}
			if (one.draft() != null) cache.store(Translator.inRound(one.entry(), round), one.draft());
			checked.add(one.checked());
		}
		return checked;
	}

	/** A library's jar is stored under its hash, and all else that can change what is found of it goes with that. */
	private String entryName(Path library, String state, String contested) {
		return TranslationCache.entryName("library",
				Hashing.sha256(String.join("\n", FORMAT, parts.text(), TranslationCache.nestedSha(library), state, contested)));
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

	private Verifier verifier(World world) {
		ClassIndex index = new ClassIndex(world.game().or(world.base()).or(world.mods()), world.tweaks(), world.additions());
		return new Verifier(platform, seams, EnumTable.EMPTY, index, world.packages(), parts.client());
	}

	/** The hash of what the platform and the Fabric mods open in the game and add to it, however they are ordered. */
	private String state(World world) {
		Map<String, List<String>> added = new TreeMap<>();
		world.additions().forEach((target, members) -> added.put(target, members.stream().distinct().sorted().toList()));
		return Translator.state(added, world.tweaks(), platform.namespace());
	}

	private Found look(Path path, String state, int round, OpenJars jars, Verifier verifier, World world, Map<String, String> hashes) {
		SafeArchive library = jars.get(path);
		if (library == null) return found(Checked.failed(path, "it can't be opened"), null, null, 0);
		String name = entryName(path, state, contested(library, jars, world, hashes));
		for (int i = round; i >= 0; i--) {
			TranslationCache.Entry entry = cache.lookup(Translator.inRound(name, i)).orElse(null);
			if (entry != null && Translator.unchanged(entry, world, hashes)) return found(cached(path, entry), null, name, 0);
		}
		Map<String, String> reads = new ConcurrentHashMap<>();
		AtomicLong length = new AtomicLong();
		AtomicLong members = new AtomicLong();
		Verifier.Looked looked = verifier.look(library, Translator.noting(world, hashes, reads, length), members::addAndGet);
		if (length.get() > Translator.MAX_READS) return found(Checked.failed(path, Translator.TOO_MANY_READS), null, name, 0);
		Checked checked = new Checked(path, looked.triggers(), looked.leftOut(), looked.additions(), null);
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("triggers", looked.triggers().stream().sorted().toList());
		metadata.put("leftOut", new TreeMap<>(looked.leftOut()));
		metadata.put("additions", new TreeMap<>(looked.additions()));
		metadata.put("reads", new TreeMap<>(reads));
		return found(checked, TranslationCache.draft(Map.of(), metadata), name, members.get() + Translator.size(reads));
	}

	/** @param more about how many bytes it holds besides the result */
	private static Found found(Checked checked, TranslationCache.Draft draft, String entry, long more) {
		return new Found(checked, draft, entry,
				more + Translator.size(checked.triggers()) + Translator.size(checked.leftOut()) + Translator.size(checked.additions()));
	}

	private static Checked cached(Path path, TranslationCache.Entry entry) {
		return new Checked(path, Set.copyOf(Translator.strings(entry.metadata().get("triggers"))), Translator.lists(entry.metadata().get("leftOut")),
				Translator.lists(entry.metadata().get("additions")), null);
	}

	/**
	 * The mixin configs to register for the libraries, those the mods bring included: not one that can't be applied, nor a
	 * name that is taken. Mixin asks the class path for a name, so a config is left out too where the file found there first,
	 * a mod's or an earlier library's, says something else. The first library with a name keeps it even where its config is
	 * left out.
	 *
	 * @param libraries in the order of the class path
	 * @param checked   what {@link #check} found
	 * @param taken     the names of the configs that are registered already
	 * @param mods      the file of a name that the class path has in a mod, so before all libraries; null when no mod has one
	 */
	public static Registration registered(List<Library> libraries, List<Checked> checked, OpenJars jars, Set<String> taken,
			Function<String, byte[]> mods) {
		Map<Path, Checked> byPath = checked.stream().collect(Collectors.toMap(Checked::path, Function.identity()));
		Set<String> names = new HashSet<>(taken);
		List<String> configs = new ArrayList<>();
		Map<Path, List<String>> shadowed = new LinkedHashMap<>();
		for (Library library : libraries) {
			SafeArchive jar = jars.get(library.path());
			if (jar == null) continue;
			Checked one = byPath.get(library.path());
			for (MixinConfig config : MixinConfigs.ofLibrary(jar)) {
				String name = config.config();
				boolean free = names.add(name);
				if (one != null && !one.uses(name)) continue; // what is told of the library says so
				byte[] first = mods.apply(name);
				// A taken name that no mod has a file of is one of the runtime library's.
				if (first == null && !taken.contains(name)) first = firstOf(libraries, jars, name);
				if (first == null || !Arrays.equals(first, read(jar, name))) {
					shadowed.computeIfAbsent(library.path(), path -> new ArrayList<>()).add(name);
				} else if (free) {
					configs.add(name);
				}
			}
		}
		return new Registration(configs, shadowed);
	}

	private static byte[] firstOf(List<Library> libraries, OpenJars jars, String name) {
		for (Library library : libraries) {
			SafeArchive jar = jars.get(library.path());
			if (jar != null && jar.contains(name)) return read(jar, name);
		}
		return null;
	}

	/** Null for what can't be read. */
	private static byte[] read(SafeArchive jar, String name) {
		try {
			return jar.read(name);
		} catch (IOException e) {
			return null;
		}
	}
}
