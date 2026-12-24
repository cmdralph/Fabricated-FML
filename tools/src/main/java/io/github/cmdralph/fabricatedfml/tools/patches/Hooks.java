package io.github.cmdralph.fabricatedfml.tools.patches;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Causes;
import io.github.cmdralph.fabricatedfml.tools.CopiedCode;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.Options;
import io.github.cmdralph.fabricatedfml.tools.Platform;
import io.github.cmdralph.fabricatedfml.tools.PlatformInputs;
import io.github.cmdralph.fabricatedfml.tools.PlatformTweaks;

/**
 * Writes the recipes for the methods the platform changes in the game: {@code recipes/<class>.recipe}, the helper classes
 * they need in {@code classes/}, and {@code listing.json} with what they cover and what is left out, and why.
 */
public final class Hooks {
	static final String LISTING = "listing.json";

	/**
	 * @param recipes the recipe files by class
	 * @param helpers the helper classes by internal name
	 */
	record Result(Map<String, byte[]> recipes, Map<String, byte[]> helpers, Map<String, Object> listing) {
	}

	/** What one source file gave. */
	private record Unit(List<Target> targets, List<LeftOut> leftOut) {
	}

	private Hooks() {
	}

	public static void run(Options options) throws IOException, MetadataException {
		long start = System.nanoTime();
		Map<String, byte[]> vanilla = Jars.read(options.paths("vanilla"));
		PlatformInputs inputs = PlatformInputs.read(options, vanilla);
		MemberList members;
		try {
			members = MemberList.parse(Files.readString(options.path("members"), StandardCharsets.UTF_8));
		} catch (JsonException e) {
			throw new MetadataException("The listing of members can't be read: " + e.getMessage());
		}
		String minecraft = options.path("minecraft").toString();
		HookRules rules = HookRules.parse(options.has("rules") ? Files.readString(options.path("rules"), StandardCharsets.UTF_8) : "", minecraft);
		Platform platform = new Platform(inputs.kind(), vanilla, Jars.read(List.of(options.path("server"))).keySet(), inputs.patched(),
				inputs.platform(), options.path("patches"), rules::game);
		Result result = generate(Games.of(platform, inputs.platform(), members, rules), options.path("patches"));
		write(options.path("out"), result);
		System.out.println("Hooks: " + result.listing().get("totals") + " in " + (System.nanoTime() - start) / 1_000_000_000 + " s");
	}

	/**
	 * The hooks as the build takes them: every rule found something, every method that has to have one has it, and what is
	 * left out for needing something says what that goes back to.
	 *
	 * @param patches the platform's patch folder
	 */
	static Result generate(Games games, Path patches) throws IOException {
		Result result = draft(games, patches);
		games.rules().checkUsed();
		requireAll(games, result);
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> leftOut = (List<Map<String, Object>>) result.listing().get("left-out");
		Causes.explain(leftOut, Map.of(), games.members().leftOut(), games.platform().patchedGame);
		return result;
	}

	/** The hooks that go with these members, whatever is still missing: the members may yet change. */
	static Result draft(Games games, Path patches) throws IOException {
		Map<String, List<String>> sources = new TreeMap<>();
		games.platform().vanilla.keySet().stream().filter(path -> path.endsWith(".class") && games.platform().patched.containsKey(path))
				.map(path -> path.substring(0, path.length() - 6)).filter(PlatformTweaks.TWEAKABLE)
				.forEach(name -> sources.computeIfAbsent(NestedClasses.outer(name), key -> new ArrayList<>()).add(name));
		Map<String, List<String>> numbered = new TreeMap<>();
		games.platform().patched.keySet().stream().filter(path -> path.endsWith(".class")).map(path -> path.substring(0, path.length() - 6))
				.filter(NestedClasses::isNumbered)
				.forEach(name -> numbered.computeIfAbsent(NestedClasses.outer(name), key -> new ArrayList<>()).add(name));

		Map<String, Unit> units = new ConcurrentHashMap<>();
		sources.entrySet().parallelStream().forEach(source -> {
			String outer = source.getKey();
			try {
				units.put(outer, unit(games, patches, outer, source.getValue(), numbered.getOrDefault(outer, List.of())));
			} catch (IOException | AnalyzerException | RuntimeException e) {
				throw new IllegalStateException("The hooks of " + outer + " can't be made", e);
			}
		});

		Map<String, Target> targets = new TreeMap<>();
		List<LeftOut> leftOut = new ArrayList<>();
		new TreeMap<>(units).values().forEach(unit -> {
			unit.targets().forEach(target -> targets.put(target.name(), target));
			leftOut.addAll(unit.leftOut());
		});
		Validation validation = new Validation(games, targets);
		validation.run();
		return result(games, targets, leftOut, validation);
	}

	/**
	 * A field that is there but never filled is worse than one that isn't, a class with a new superclass can't keep a
	 * constructor that calls the old one's, and the rules ask for some.
	 *
	 * @throws IllegalStateException naming every method that has to have a hook and has none, with why
	 */
	private static void requireAll(Games games, Result result) {
		List<String> missing = new ArrayList<>();
		for (String type : games.requiring()) {
			ClassNode recipes = result.recipes().containsKey(type) ? Games.node(result.recipes().get(type), ClassReader.SKIP_CODE) : null;
			for (String method : new TreeSet<>(games.required(type))) {
				if (has(recipes, method)) continue;
				String key = type + "#" + method;
				missing.add(key + " (" + ((List<?>) result.listing().get("left-out")).stream().map(one -> (Map<?, ?>) one)
						.filter(one -> one.get("key").equals(key)).map(one -> String.valueOf(one.get("detail"))).findFirst()
						.orElse("the game's is the same") + ")");
			}
		}
		if (!missing.isEmpty()) {
			throw new IllegalStateException("These methods have to get hooks, as they give added fields their values, call the constructor "
					+ "of a new superclass or are in the rules, and don't; a rule that keeps one the game's leaves what needs it out: " + missing);
		}
	}

	private static boolean has(ClassNode recipes, String method) {
		return recipes != null && recipes.methods.stream().anyMatch(one -> (one.name + one.desc).equals(method));
	}

	private static Unit unit(Games games, Path patches, String outer, List<String> classes, List<String> numbered)
			throws IOException, AnalyzerException {
		Path file = games.platform().patchFile(patches, outer);
		PatchLines lines = Files.exists(file) ? PatchLines.parse(Files.readString(file, StandardCharsets.UTF_8)) : PatchLines.NONE;
		List<String> gameNumbered = classes.stream().filter(NestedClasses::isNumbered).toList();
		Helpers helpers = new Helpers(games, outer, numbered, gameNumbered);
		List<Target> targets = new ArrayList<>();
		List<LeftOut> leftOut = new ArrayList<>();
		CopiedCode copied = null;
		for (String name : classes.stream().sorted().toList()) {
			byte[] vanilla = games.platform().vanilla.get(name + ".class");
			byte[] patched = games.platform().patched.get(name + ".class");
			if (Arrays.equals(vanilla, patched) || NestedClasses.isSwitchMap(Games.node(vanilla, ClassReader.SKIP_CODE))) continue;
			ClassNode game = Games.node(vanilla, 0);
			ClassNode after = helpers.normalised(name);
			// Where the constructors are replaced by the platform's for the new superclass, they call that one's.
			if (!games.platform().shapes.constructors().containsKey(name)) Helpers.gameSuperCalls(after, game.superName);
			Variables.restore(game, after, games.rules(), games.platform().kind.namedVariables());
			BothCalls.restore(game, after, games.rules());
			List<Selection.Picked> picked = new Selection(games, game, after, helpers::table, lines, leftOut).pick();
			if (picked.isEmpty()) continue;
			if (copied == null) copied = new CopiedCode(games.platform().nest(name));
			ClassPatch patch = new ClassPatch(game, after, copied, games.rules(), games.platform().kind);
			patch.write(picked);
			targets.add(new Target(name, vanilla, after, helpers, picked, patch));
		}
		return new Unit(targets, leftOut);
	}

	private static Result result(Games games, Map<String, Target> targets, List<LeftOut> leftOut, Validation validation) {
		Map<String, byte[]> recipes = new TreeMap<>();
		List<Map<String, Object>> classes = new ArrayList<>();
		Map<String, Integer> kinds = new LinkedHashMap<>();
		for (Selection.Kind kind : Selection.Kind.values()) kinds.put(kind.name().toLowerCase(java.util.Locale.ROOT), 0);
		for (Target target : targets.values()) {
			for (Selection.Picked picked : target.picked()) {
				String key = picked.method().name + picked.method().desc;
				if (target.drafts().containsKey(key)) continue;
				LeftOut failure = target.patch().failures().get(key);
				if (failure == null) throw new IllegalStateException(target.name() + "#" + key + " is gone without a reason");
				leftOut.add(failure);
			}
			if (target.methods().isEmpty()) continue;
			recipes.put(target.name(), target.file());
			List<Map<String, Object>> methods = new ArrayList<>();
			for (String method : target.methods()) {
				String kind = target.drafts().get(method).kind().name().toLowerCase(java.util.Locale.ROOT);
				kinds.merge(kind, 1, Integer::sum);
				Map<String, Object> one = ordered("method", method, "kind", kind);
				if (games.required(target.name()).contains(method)) one.put("required", true);
				methods.add(one);
			}
			Map<String, Object> entry = ordered("class", target.name(), "side", games.platform().onServer(target.name()) ? "common" : "client");
			entry.put("methods", methods);
			classes.add(entry);
		}

		Map<String, byte[]> helpers = new TreeMap<>();
		Map<String, List<String>> nested = new TreeMap<>();
		validation.helpers().forEach((helper, fields) -> {
			String outer = helper.substring(0, helper.indexOf(Helpers.MARK));
			Target target = targets.values().stream().filter(one -> NestedClasses.outer(one.name()).equals(outer)).findFirst().orElseThrow();
			helpers.put(helper, target.helpers().bytes(helper, fields));
			nested.computeIfAbsent(outer, key -> new ArrayList<>()).add(helper);
		});

		leftOut.sort(Comparator.comparing(LeftOut::key).thenComparing(LeftOut::reason));
		Map<String, Integer> reasons = new TreeMap<>();
		leftOut.forEach(left -> reasons.merge(left.reason().id(), 1, Integer::sum));
		Map<String, Object> totals = new LinkedHashMap<>();
		totals.put("classes", classes.size());
		totals.put("methods", kinds.values().stream().mapToInt(Integer::intValue).sum());
		totals.putAll(kinds);
		totals.put("helpers", helpers.size());
		totals.put("left-out", leftOut.size());
		totals.put("left-out-by-reason", reasons);

		Map<String, Object> listing = new LinkedHashMap<>();
		listing.put("totals", totals);
		listing.put("classes", classes);
		listing.put("left-out", leftOut.stream().map(LeftOut::json).toList());
		listing.put("tweaks", validation.tweaks().write(games.platform().kind.namespace()).lines().skip(1).toList());
		listing.put("helpers", nested);
		return new Result(recipes, helpers, listing);
	}

	private static Map<String, Object> ordered(String first, String one, String second, String other) {
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put(first, one);
		entry.put(second, other);
		return entry;
	}

	/** Writes {@code recipes/}, {@code classes/} and the listing; files of an earlier run are removed first. */
	static void write(Path out, Result result) throws IOException {
		clear(out.resolve("recipes"), ClassRecipes.SUFFIX);
		clear(out.resolve("classes"), ".class");
		for (Map.Entry<String, byte[]> entry : result.recipes().entrySet()) {
			write(out.resolve("recipes").resolve(entry.getKey() + ClassRecipes.SUFFIX), entry.getValue());
		}
		for (Map.Entry<String, byte[]> entry : result.helpers().entrySet()) {
			write(out.resolve("classes").resolve(entry.getKey() + ".class"), entry.getValue());
		}
		Files.createDirectories(out);
		Files.writeString(out.resolve(LISTING), Json.write(result.listing(), true), StandardCharsets.UTF_8);
	}

	private static void write(Path file, byte[] data) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, data);
	}

	private static void clear(Path folder, String suffix) throws IOException {
		if (!Files.isDirectory(folder)) return;
		List<Path> old;
		try (Stream<Path> files = Files.walk(folder)) {
			old = files.filter(file -> file.toString().endsWith(suffix)).toList();
		}
		for (Path file : old) Files.delete(file);
	}
}
