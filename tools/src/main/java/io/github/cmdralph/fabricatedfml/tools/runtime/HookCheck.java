package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.patch.HookClashes;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Finds the generated hooks that Fabric API's mixins or our own no longer fit. The launch would leave such a hook out, for
 * every player: so each has to be looked at, and be in the platform's {@code hooks.rules} or be settled by a mixin of ours. So has
 * each hook that relies on one of those ({@code needs.json}), which the launch would leave out with it.
 *
 * <p>Arguments: the file to write when there is none, the runtime library, the table of class shapes, then the class path
 * with the game and Fabric API. {@code --rules <file>} goes before them to name other rules than NeoForge's.
 */
public final class HookCheck {
	private static final String METADATA = "fabric.mod.json";
	private static final String CONFIG = ".mixins.json";

	private HookCheck() {
	}

	public static void main(String[] given) throws IOException, JsonException {
		LeadingOptions options = LeadingOptions.of(given, Set.of("rules"));
		String[] args = options.rest();
		List<Path> jars = new ArrayList<>();
		for (int i = 3; i < args.length; i++) {
			if (Files.isRegularFile(Path.of(args[i]))) jars.add(Path.of(args[i]));
		}
		List<Map<String, byte[]>> mods = new ArrayList<>();
		for (Path jar : jars) {
			Map<String, byte[]> files = Jars.read(List.of(jar));
			if (files.containsKey(METADATA)) mods.add(files);
		}
		List<String> found = find(Jars.read(List.of(Path.of(args[1]))), ClassShapes.parse(Files.readString(Path.of(args[2]))), Jars.read(jars), mods);
		if (!found.isEmpty()) {
			System.err.println(failure(found, options.named().getOrDefault("rules", "neoforge/hooks.rules")));
			System.exit(1);
		}
		Files.writeString(Path.of(args[0]), "");
	}

	/** What the build says, with the line for the rules that keeps each hook the game's. */
	static String failure(List<String> found, String rules) {
		StringBuilder failure = new StringBuilder("Mixins that fit the game don't fit these hooks. Settle each with a mixin of ours, or keep it "
				+ "the game's with its line in " + rules + ":");
		for (String line : found) {
			int mod = line.indexOf(": ");
			failure.append("\n  game ").append(line, 0, mod).append("\n    for ").append(line.substring(mod + 2));
		}
		return failure.toString();
	}

	/**
	 * @param library the runtime library's files
	 * @param game    the game's classes, by path
	 * @param mods    the files of each Fabric mod
	 * @return each hook as {@code class#method}, with the mod, its mixin and what the hook would do to it
	 */
	static List<String> find(Map<String, byte[]> library, ClassShapes shapes, Map<String, byte[]> game, List<Map<String, byte[]>> mods)
			throws IOException, JsonException {
		List<Installed> all = new ArrayList<>();
		for (Map<String, byte[]> files : mods) {
			Map<String, Object> metadata = Json.parseObject(new String(files.get(METADATA), StandardCharsets.UTF_8));
			all.add(new Installed(String.valueOf(metadata.get("id")), configs(metadata.get("mixins")), null, files::get,
					LoaderRange.takesOld(metadata)));
		}
		all.add(new Installed("fabricated-fml", library.keySet().stream().filter(file -> file.endsWith(CONFIG) && file.indexOf('/') < 0).toList(), null,
				library::get));
		GamePatches patches = new GamePatches(library.keySet(), library::get, shapes);
		Map<String, HookClashes.Clash> found = new HashMap<>();
		for (boolean client : new boolean[] {true, false}) {
			for (HookClashes.Clash clash : HookClashes.find(all, Jars.classes(game), patches, client)) {
				found.putIfAbsent(clash.type() + "#" + clash.method() + ": " + clash.mod() + ", " + clash.mixin(), clash);
			}
		}
		List<String> lines = new ArrayList<>();
		for (String key : new TreeSet<>(found.keySet())) lines.add(key + ": " + found.get(key).reason());
		return lines;
	}

	/** The configs of both sides: a mixin into a class the server lacks finds it in the game's build of the client. */
	private static List<String> configs(Object mixins) {
		List<String> configs = new ArrayList<>();
		if (!(mixins instanceof List<?> list)) return configs;
		for (Object one : list) configs.add(String.valueOf(one instanceof Map<?, ?> entry ? entry.get("config") : one));
		return configs;
	}
}
