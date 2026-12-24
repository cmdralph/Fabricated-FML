package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.forge.ForgePasses;
import io.github.cmdralph.fabricatedfml.core.forge.RefusedClassException;
import io.github.cmdralph.fabricatedfml.core.forge.Side;
import io.github.cmdralph.fabricatedfml.core.forge.WrongSideException;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.names.JarRenamer;
import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Writes Forge jars once more for the game that runs them: with its names, and with the changes that Forge makes to classes as
 * it loads them. A class that is of the other side is left out; one that can't be changed stays as it is. A copy is kept by its
 * contents in the cache, so that a later launch takes it without opening the jar it was made from. With it is kept what classes
 * outside the jar were found to be, as what was written depends on that: the copy is made again when another jar's update
 * changes one of those answers. Nothing of a jar is loaded or run.
 */
public final class Renaming {
	private static final String RECORD = "copy.json";
	private static final String CLASS = ".class";
	private static final int MAX_RECORD = 64 << 20;
	/** As much as is kept of why something is wrong. */
	private static final int MAX_REASON = 500;

	/** A jar to write again, as it was found, with what its metadata says are mixin configs and access transformers. */
	record Jar(Path path, String sha256, Set<String> mixinConfigs, Set<String> accessTransformers) {
	}

	/**
	 * The copy of a jar and what making it said.
	 *
	 * @param leftOut   the classes that are of the other side and aren't in the copy, by their names there
	 * @param unrenamed the entries that stay as they are because they can't be read, each with why
	 * @param doubtful  the entries in which something may not be found when the game runs, each with the first such thing
	 * @param refused   the classes that can't be changed as Forge changes them, each with why
	 */
	record Copy(Path path, List<String> leftOut, Map<String, String> unrenamed, Map<String, String> doubtful, Map<String, String> refused) {
	}

	/** What became of a jar: a copy, or why it can't be used. */
	record Outcome(Copy copy, String problem) {
	}

	/** What the cache has of a copy. {@code others} tells the jars that there were when {@code outside} was asked. */
	private record Kept(String jar, String others, Map<String, List<String>> outside, Copy copy) {
	}

	private final TranslationCache cache;
	private final Names names;
	/** The hash of the table, this build and the side: copies of one of each are of no use to another. */
	private final String table;
	private final String build;
	private final Side side;
	private final ClassBytesSource game;
	private final List<Path> platform;
	private final long maxCopy;

	/**
	 * @param table    the text of the table of names
	 * @param build    what tells one build of Fabricated-FML from another
	 * @param client   whether this launch is a client's
	 * @param game     the game's classes as Fabric Loader loads them
	 * @param platform the jars with the platform's own classes, under the names that run
	 * @throws IllegalArgumentException if the table is none
	 */
	public Renaming(TranslationCache cache, String table, String build, boolean client, ClassBytesSource game, List<Path> platform) {
		this(cache, table, build, client, game, platform, ArchiveLimits.DEFAULTS.maxJarBytes());
	}

	/** @param maxCopy the largest copy that can be opened again */
	Renaming(TranslationCache cache, String table, String build, boolean client, ClassBytesSource game, List<Path> platform, long maxCopy) {
		this.cache = cache;
		this.names = Names.parse(table);
		this.table = Hashing.sha256(table);
		this.build = build;
		this.side = client ? Side.CLIENT : Side.SERVER;
		this.game = game;
		this.platform = List.copyOf(platform);
		this.maxCopy = maxCopy;
	}

	/** The classes of the game that a dedicated server doesn't have. */
	Set<String> clientClasses() {
		return names.clientClasses();
	}

	/**
	 * Writes each jar again, several at once, or takes the copy that there is. One that can't be read, or takes too much,
	 * costs only itself.
	 *
	 * @param jars no two of the same path
	 * @return by path, what became of each
	 */
	Map<Path, Outcome> write(List<Jar> jars, Fence fence) throws IOException {
		try (JarPool pool = new JarPool()) {
			// Of two jars with one class the same is asked at every launch.
			List<Jar> ordered = jars.stream().sorted(Comparator.comparing(Jar::sha256).thenComparing(Jar::path)).toList();
			ClassBytesSource running = game.or(new OpenJars(platform, pool));
			ModHierarchy hierarchy = new ModHierarchy(names, running, ordered.stream().map(Jar::path).toList(), pool);
			Map<Path, String> found = new LinkedHashMap<>();
			ordered.forEach(jar -> found.put(jar.path(), jar.sha256()));
			String all = Hashing.sha256(String.join("\n", found.values()));
			List<Fence.Outcome<Outcome>> written = fence.run(ordered.stream().map(Jar::path).toList(), () -> null,
					(nothing, part) -> write(ordered.get(part), hierarchy, all, found), Renaming::size);
			Map<Path, Outcome> outcomes = new LinkedHashMap<>();
			for (int i = 0; i < ordered.size(); i++) {
				Fence.Outcome<Outcome> one = written.get(i);
				outcomes.put(ordered.get(i).path(), one.value() != null ? one.value() : new Outcome(null, one.problem()));
			}
			return outcomes;
		}
	}

	private static long size(Outcome outcome) {
		Copy copy = outcome.copy();
		if (copy == null) return MAX_REASON;
		long size = 0;
		for (String name : copy.leftOut()) size += name.length();
		for (Map<String, String> some : List.of(copy.unrenamed(), copy.doubtful(), copy.refused())) {
			for (Map.Entry<String, String> one : some.entrySet()) size += one.getKey().length() + one.getValue().length();
		}
		return size;
	}

	private Outcome write(Jar jar, ModHierarchy hierarchy, String all, Map<Path, String> found) throws IOException {
		String entry = TranslationCache.entryName("names", Hashing.sha256(String.join("\n", jar.sha256(), table, build, side.name())));
		// What the nested jars' index calls the copy of this jar.
		String index = "names/" + table + "/" + build + "/" + side;
		Copy kept = kept(entry, index, jar, hierarchy, all);
		if (kept != null) return new Outcome(kept, null);
		try {
			return make(entry, index, jar, hierarchy, all, found);
		} catch (IOException e) {
			return new Outcome(null, e.getMessage());
		}
	}

	/** The copy that an earlier launch made, if it is still there and would be made the same. */
	private Copy kept(String entry, String index, Jar jar, ModHierarchy hierarchy, String all) {
		TranslationCache.Entry record = cache.lookup(entry, RECORD).orElse(null);
		if (record == null) return null;
		Map<String, Object> json;
		try {
			json = Json.parseObject(Files.readString(record.file(RECORD), StandardCharsets.UTF_8), MAX_RECORD);
		} catch (IOException | JsonException e) {
			return null;
		}
		String sha = String.valueOf(json.get("jar"));
		Path path = cache.storedNested(sha, jar.sha256(), index).orElse(null);
		if (path == null) return null;
		Map<String, List<String>> outside = new TreeMap<>(Translator.lists(json.get("outside")));
		Copy copy = new Copy(path, Translator.strings(json.get("leftOut")), texts(json.get("unrenamed")), texts(json.get("doubtful")),
				texts(json.get("refused")));
		if (all.equals(json.get("others"))) return copy;
		// Other jars than then: what they say now has to be what they said.
		for (Map.Entry<String, List<String>> answer : outside.entrySet()) {
			Fence.check();
			if (!hierarchy.outside(answer.getKey()).equals(answer.getValue())) return null;
		}
		keep(entry, new Kept(sha, all, outside, copy));
		return copy;
	}

	private static Map<String, String> texts(Object value) {
		Map<String, String> texts = new TreeMap<>();
		if (value instanceof Map<?, ?> all) all.forEach((key, text) -> texts.put(String.valueOf(key), String.valueOf(text)));
		return texts;
	}

	private Outcome make(String entry, String index, Jar jar, ModHierarchy hierarchy, String all, Map<Path, String> found) throws IOException {
		Set<String> leftOut = new TreeSet<>();
		Map<String, String> refused = new TreeMap<>();
		Map<String, List<String>> outside = new TreeMap<>();
		Set<Path> answered = new HashSet<>();
		AtomicReference<JarRenamer.Report> report = new AtomicReference<>();
		Path copy;
		try (SafeArchive archive = SafeArchive.open(jar.path(), ArchiveLimits.DEFAULTS)) {
			Names.Supertypes supertypes = hierarchy.of(archive, outside, answered);
			ForgePasses passes = new ForgePasses(side, hierarchy.renamed(supertypes));
			JarRenamer.ClassStep step = (name, data) -> {
				try {
					return passes.apply(data);
				} catch (WrongSideException e) {
					leftOut.add(className(name));
					return null;
				} catch (RefusedClassException e) {
					refused.put(name, Lines.clean(e.getMessage(), MAX_REASON));
					return data;
				}
			};
			Set<String> configs = new LinkedHashSet<>(jar.mixinConfigs());
			// What a library's manifest names, which no metadata does.
			MixinConfigs.ofLibrary(archive).forEach(config -> configs.add(config.config()));
			copy = cache.storeNested(out -> {
				report.set(JarRenamer.rename(archive, out, names, supertypes, configs, jar.accessTransformers(), step));
				if (!cache.isStill(jar.path(), jar.sha256())) throw new ArchiveException("it changed while the game was starting; start the game again");
			}, jar.sha256(), index);
		}
		if (Files.size(copy) > maxCopy) return new Outcome(null, "with the game's names it would be larger than " + (maxCopy >> 20) + " MB");
		Copy made = new Copy(copy, List.copyOf(leftOut), report.get().unrenamed(), report.get().doubtful(), refused);
		// An answer of a jar that isn't the one that was found any more would be remembered as that one's.
		if (answered.stream().allMatch(path -> cache.isStill(path, found.get(path)))) {
			keep(entry, new Kept(TranslationCache.nestedSha(copy), all, outside, made));
		}
		return new Outcome(made, null);
	}

	/** The name of the class in an entry, whatever version of Java the entry is for. */
	private static String className(String entry) {
		int start = 0;
		if (entry.startsWith("META-INF/versions/")) start = entry.indexOf('/', "META-INF/versions/".length()) + 1;
		return entry.substring(start, entry.length() - CLASS.length());
	}

	private void keep(String entry, Kept kept) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("jar", kept.jar());
		json.put("others", kept.others());
		json.put("outside", new TreeMap<>(kept.outside()));
		json.put("leftOut", new ArrayList<>(kept.copy().leftOut()));
		json.put("unrenamed", new TreeMap<>(kept.copy().unrenamed()));
		json.put("doubtful", new TreeMap<>(kept.copy().doubtful()));
		json.put("refused", new TreeMap<>(kept.copy().refused()));
		cache.store(entry, Map.of(RECORD, Json.write(json, false).getBytes(StandardCharsets.UTF_8)), Map.of());
	}
}
