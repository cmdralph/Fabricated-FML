package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * Writes the {@code seams.json} of the hand-written mixins with the generated hooks each of them relies on, as one that asks
 * the platform to note what is placed needs the hooks that note it, and with what in a mod asks for it on this version. The
 * mixins are read as the hooks are, so that both load by the same rules. The hand-written file says what these can't see.
 */
public final class OwnSeamsCommand {
	/** The seam of what our mixins that are always there need. */
	private static final String ALWAYS = "runtime";

	private OwnSeamsCommand() {
	}

	/**
	 * @param options {@code vanilla}, {@code patched}, {@code platform} and {@code listing} as for {@code hookseams};
	 *                {@code hooks}, what that wrote; {@code ours}, the folders of the runtime library's classes and
	 *                resources; {@code seams}, the hand-written file; {@code out}
	 */
	public static void run(Options options) throws IOException {
		OwnMixins.Own own = OwnMixins.read(options.paths("ours"), Vocabulary.of(options).platform());
		Set<Listing.Method> all = new TreeSet<>();
		own.mixins().values().forEach(all::addAll);
		Game game = Game.read(options, own.classes());
		HookSeams.Result result = HookSeams.of(game, HookseamsCommand.listing(options.path("listing")),
				HookseamsCommand.files(game.vocabulary, options.paths("platform")), all);

		Map<String, Set<String>> always = always(options.path("hooks"));
		// Our runtime listens to events and runs the platform's code too, whenever a mod is there.
		Map<String, Set<String>> kept = new TreeMap<>();
		result.seams().stream().filter(seam -> seam.id().equals(HookSeams.ALWAYS)).forEach(seam -> add(kept, seam.methods()));

		Map<String, Object> file = parse(options.path("seams"));
		List<Object> written = new ArrayList<>();
		Set<String> listed = new TreeSet<>();
		Map<String, String> sizes = new LinkedHashMap<>();
		for (Object one : (List<?>) file.get("seams")) {
			Map<String, Object> seam = new LinkedHashMap<>();
			((Map<?, ?>) one).forEach((key, value) -> seam.put(String.valueOf(key), value));
			Map<String, Set<String>> methods = methods(seam.get("methods"));
			List<HookSeams.Own> parts = new ArrayList<>();
			for (Object config : (List<?>) seam.get("configs")) {
				listed.add(String.valueOf(config));
				if (!own.mixins().containsKey(String.valueOf(config))) throw new IOException("The seam " + seam.get("id") + " names " + config + ", which isn't there");
				own.mixins().get(String.valueOf(config)).forEach(part -> parts.add(result.own().get(part)));
			}
			parts.forEach(part -> add(methods, part.with()));
			remove(methods, always);
			if (!methods.isEmpty()) seam.put("methods", methods);
			// One without triggers is always there.
			Set<String> triggers = new TreeSet<>();
			if (seam.get("triggers") instanceof List<?> some) some.forEach(trigger -> triggers.add(String.valueOf(trigger)));
			if (!triggers.isEmpty()) {
				parts.forEach(part -> triggers.addAll(part.triggers()));
				if (parts.stream().anyMatch(HookSeams.Own::always)) triggers.clear();
			}
			seam.put("triggers", List.copyOf(triggers));
			sizes.put(String.valueOf(seam.get("id")), triggers.size() + "/" + size(methods));
			written.add(seam);
		}
		own.mixins().forEach((config, methods) -> {
			if (!listed.contains(config)) methods.forEach(part -> add(kept, result.own().get(part).with()));
		});
		remove(kept, always);
		kept.keySet().removeIf(type -> !type.startsWith("net/minecraft/") && !type.startsWith("com/mojang/"));
		if (!kept.isEmpty()) written.add(alwaysThere(kept));
		sizes.put(ALWAYS, "0/" + size(kept));
		Files.writeString(options.path("out"), Json.write(Map.of("seams", written), false) + "\n");
		System.out.println("Our own seams, with their triggers and the hooks they need: " + sizes);
	}

	/** The seam of what is always there, its keys in one order, so that a build writes the same file each time. */
	private static Map<String, Object> alwaysThere(Map<String, Set<String>> methods) {
		Map<String, Object> seam = new LinkedHashMap<>();
		seam.put("id", ALWAYS);
		seam.put("triggers", List.of());
		seam.put("methods", methods);
		return seam;
	}

	private static Map<String, Set<String>> always(Path hooks) throws IOException {
		Map<String, Set<String>> always = new TreeMap<>();
		for (Object one : (List<?>) parse(hooks).get("seams")) {
			if (one instanceof Map<?, ?> seam && HookSeams.ALWAYS.equals(seam.get("id"))) always.putAll(methods(seam.get("methods")));
		}
		return always;
	}

	private static Map<String, Object> parse(Path file) throws IOException {
		try {
			return Json.parseObject(Files.readString(file), Integer.MAX_VALUE);
		} catch (JsonException e) {
			throw new IOException(file + " is broken: " + e.getMessage(), e);
		}
	}

	private static Map<String, Set<String>> methods(Object value) {
		Map<String, Set<String>> methods = new TreeMap<>();
		if (value instanceof Map<?, ?> map) {
			map.forEach((type, some) -> ((List<?>) some).forEach(method -> methods.computeIfAbsent(String.valueOf(type), key -> new TreeSet<>()).add(String.valueOf(method))));
		}
		return methods;
	}

	private static void add(Map<String, Set<String>> methods, Set<Listing.Method> more) {
		more.forEach(method -> methods.computeIfAbsent(method.owner(), key -> new TreeSet<>()).add(method.method()));
	}

	private static void add(Map<String, Set<String>> methods, Map<String, Set<String>> more) {
		more.forEach((type, some) -> methods.computeIfAbsent(type, key -> new TreeSet<>()).addAll(some));
	}

	private static void remove(Map<String, Set<String>> methods, Map<String, Set<String>> less) {
		less.forEach((type, some) -> methods.computeIfPresent(type, (key, own) -> {
			own.removeAll(some);
			return own.isEmpty() ? null : own;
		}));
	}

	private static int size(Map<String, Set<String>> methods) {
		return methods.values().stream().mapToInt(Set::size).sum();
	}
}
