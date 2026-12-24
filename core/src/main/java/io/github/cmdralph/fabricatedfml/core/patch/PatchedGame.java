package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * The classes the game gets, as a jar in the cache that is made once for the same key and hooks.
 *
 * @param jar      the classes that aren't as the game has them
 * @param errors   the classes that got neither additions nor hooks, with why
 * @param warnings the hooks that stay the game's because the game's code isn't what it was, or because they rely on one that
 *                 does, with why
 */
public record PatchedGame(Path jar, List<String> errors, List<String> warnings) {
	private static final String JAR = "game.jar";
	private static final int MAX_LINE = 600;

	/**
	 * The hooks the game needs: those of the seams that are needed, all of each class that a mod has a mixin into, as the
	 * mixin was checked against that, with what those rely on, and none of those that stay the game's.
	 *
	 * @param methods the methods of the needed seams, by class
	 * @param mixed   the classes mods have mixins into
	 * @param kept    the methods that stay the game's, by class
	 */
	static Map<String, Set<String>> wanted(GamePatches patches, Map<String, Set<String>> methods, Set<String> mixed, Map<String, Set<String>> kept)
			throws IOException {
		Map<String, Set<String>> wanted = new TreeMap<>(methods);
		List<String> brought = new ArrayList<>();
		for (String type : mixed) {
			Set<String> seamed = wanted.getOrDefault(type, Set.of());
			Set<String> all = new TreeSet<>(patches.hooks(type));
			for (String method : all) {
				if (!seamed.contains(method)) brought.add(type + "#" + method);
			}
			all.addAll(seamed);
			wanted.put(type, all);
		}
		Predicate<String> stays = hook -> kept.getOrDefault(type(hook), Set.of()).contains(method(hook));
		for (String hook : HookNeeds.reliedOn(brought, stays, patches)) {
			Set<String> some = new TreeSet<>(wanted.getOrDefault(type(hook), Set.of()));
			some.add(method(hook));
			wanted.put(type(hook), some);
		}
		wanted.replaceAll((type, some) -> {
			Set<String> left = new TreeSet<>(some);
			left.removeAll(kept.getOrDefault(type, Set.of()));
			return left;
		});
		wanted.values().removeIf(Set::isEmpty);
		return wanted;
	}

	/** The class of a hook that is named as {@code class#name(args)ret}. */
	private static String type(String hook) {
		return hook.substring(0, hook.indexOf('#'));
	}

	private static String method(String hook) {
		return hook.substring(hook.indexOf('#') + 1);
	}

	/**
	 * @param key  what tells one game and build, with its seams, from another
	 * @param game the game's classes as Fabric Loader would load them
	 * @param hit  what the loaded mods hit, as {@link Seams#collect} notes it
	 * @param kept the methods that stay the game's, by class
	 */
	public static PatchedGame of(TranslationCache cache, List<String> key, GamePatches patches, ClassBytesSource game, Seams seams,
			Collection<String> hit, Map<String, Set<String>> kept) throws IOException {
		String name = TranslationCache.entryName("game",
				Hashing.sha256(Json.write(Arrays.asList(key, hit.stream().sorted().toList(), sorted(kept), sorted(patches.brought()), patches.hidden()), false)));
		TranslationCache.Entry entry = cache.lookup(name, JAR).orElse(null);
		// Which hooks that makes is only asked of the seams and the recipes when there is a jar to make.
		if (entry == null) entry = make(cache, name, patches, game, wanted(patches, seams.methods(hit), Seams.mixed(hit), kept), kept);
		return new PatchedGame(entry.file(JAR), lines(entry.metadata().get("errors")), lines(entry.metadata().get("warnings")));
	}

	private static Map<String, Object> sorted(Map<String, Set<String>> methods) {
		Map<String, Object> sorted = new TreeMap<>();
		methods.forEach((type, some) -> sorted.put(type, some.stream().sorted().toList()));
		return sorted;
	}

	private record Made(String type, byte[] before, GamePatches.Patched after) {
	}

	private static List<Made> patched(GamePatches patches, ClassBytesSource game, Set<String> types, Map<String, Set<String>> wanted)
			throws IOException {
		try {
			return types.parallelStream().map(type -> {
				try {
					byte[] data = game.read(type);
					// The game of one side lacks classes of the other.
					return data == null ? null : new Made(type, data, patches.patch(type, data, wanted.getOrDefault(type, Set.of())::contains));
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			}).filter(Objects::nonNull).toList();
		} catch (UncheckedIOException e) {
			throw new IOException(e.getCause().getMessage(), e.getCause());
		}
	}

	/**
	 * Patches the classes until no hook is left that relies on one that stays the game's, whether for a mod or for what
	 * patching refused.
	 *
	 * @param wanted loses the hooks that rely on refused ones
	 * @param why    gets the hooks that stay the game's for what patching made of the classes, as {@code class#name(args)ret}
	 * @return what was made of each class, by name
	 */
	private static Map<String, Made> settled(GamePatches patches, ClassBytesSource game, Map<String, Set<String>> wanted,
			Map<String, Set<String>> kept, Map<String, String> why) throws IOException {
		Set<String> gone = hooks(kept);
		Map<String, Made> made = new TreeMap<>();
		Set<String> again = patches.classes(wanted.keySet());
		while (!again.isEmpty()) {
			for (Made one : patched(patches, game, again, wanted)) {
				made.put(one.type(), one);
				without(one, wanted).forEach(method -> gone.add(one.type() + "#" + method));
			}
			again = new TreeSet<>();
			for (Map.Entry<String, String> one : HookNeeds.lost(gone, patches).entrySet()) {
				Set<String> some = wanted.get(type(one.getKey()));
				Made there = made.get(type(one.getKey()));
				if (some == null || !some.remove(method(one.getKey())) || there == null || there.after().failure() != null) continue;
				why.put(one.getKey(), HookNeeds.reason(one.getValue()));
				again.add(there.type());
			}
		}
		for (Made one : made.values()) {
			one.after().refused().forEach((method, refused) -> why.put(one.type() + "#" + method, refused));
		}
		return made;
	}

	/** The hooks of a class that patching didn't put in: those it refused, or all of a class that got nothing. */
	private static Set<String> without(Made one, Map<String, Set<String>> wanted) {
		return one.after().failure() == null ? one.after().refused().keySet() : wanted.getOrDefault(one.type(), Set.of());
	}

	/** The methods of each class as {@code class#name(args)ret}. */
	private static Set<String> hooks(Map<String, Set<String>> methods) {
		Set<String> hooks = new TreeSet<>();
		methods.forEach((type, some) -> some.forEach(method -> hooks.add(type + "#" + method)));
		return hooks;
	}

	/**
	 * The hooks that stay the game's because they rely on one that patching refuses, by class. {@link #of} finds them out as it
	 * makes the classes; this is for what has to know before, and patches only what another relies on.
	 *
	 * @param kept the methods that stay the game's, by class
	 */
	static Map<String, Set<String>> lostToRefused(GamePatches patches, ClassBytesSource game, Map<String, Set<String>> kept) throws IOException {
		Set<String> gone = hooks(kept);
		Map<String, Set<String>> relied = new TreeMap<>();
		for (String hook : HookNeeds.members(patches)) {
			if (!gone.contains(hook)) relied.computeIfAbsent(type(hook), key -> new TreeSet<>()).add(method(hook));
		}
		for (Made one : patched(patches, game, relied.keySet(), relied)) {
			without(one, relied).forEach(method -> gone.add(one.type() + "#" + method));
		}
		Map<String, Set<String>> lost = new TreeMap<>();
		for (String hook : HookNeeds.lost(gone, patches).keySet()) lost.computeIfAbsent(type(hook), key -> new TreeSet<>()).add(method(hook));
		return lost;
	}

	private static TranslationCache.Entry make(TranslationCache cache, String name, GamePatches patches, ClassBytesSource game,
			Map<String, Set<String>> wanted, Map<String, Set<String>> kept) throws IOException {
		Map<String, String> why = new TreeMap<>();
		Map<String, Made> made = settled(patches, game, wanted, kept, why);
		Map<String, byte[]> classes = new LinkedHashMap<>();
		List<String> errors = new ArrayList<>();
		List<String> warnings = new ArrayList<>();
		for (Made one : made.values()) {
			String type = one.type().replace('/', '.');
			if (one.after().bytes() != one.before()) classes.put(one.type() + ".class", one.after().bytes());
			if (one.after().failure() != null) {
				errors.add(Lines.clean("Nothing of the platform's could be put into " + type + ": " + one.after().failure(), MAX_LINE));
			}
			patches.handedOver(one.type()).forEach((constructor, parent) -> {
				if (wanted.getOrDefault(one.type(), Set.of()).contains(constructor) && !without(one, wanted).contains(constructor)) return;
				warnings.add(Lines.clean(type + "." + constructor + " is the game's, so what " + parent.replace('/', '.') + " sets up there is missing",
						MAX_LINE));
			});
		}
		why.forEach((hook, reason) -> warnings.add(Lines.clean(type(hook).replace('/', '.') + "." + method(hook) + " stays the game's: " + reason,
				MAX_LINE)));
		ByteArrayOutputStream jar = new ByteArrayOutputStream();
		DeterministicJarWriter.write(jar, classes);
		return cache.store(name, Map.of(JAR, jar.toByteArray()), Map.of("errors", errors, "warnings", warnings));
	}

	private static List<String> lines(Object value) {
		return value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
	}
}
