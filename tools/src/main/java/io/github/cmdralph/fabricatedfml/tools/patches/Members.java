package io.github.cmdralph.fabricatedfml.tools.patches;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.tools.AddedMembers;
import io.github.cmdralph.fabricatedfml.tools.Causes;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Options;
import io.github.cmdralph.fabricatedfml.tools.Platform;
import io.github.cmdralph.fabricatedfml.tools.PlatformInputs;

/**
 * Writes the added members. What can be taken depends on the hooks, as a member may call a method that only a hook brings,
 * and the hooks depend on what is taken. So the members are first taken as if every method the platform has were there,
 * and then again with what the hooks that go with them bring, until that changes nothing. Members that need each other
 * through a hook stay in this way, and what nothing brings goes out.
 */
public final class Members {
	private Members() {
	}

	public static void run(Options options) throws IOException, MetadataException {
		long start = System.nanoTime();
		Map<String, byte[]> vanilla = Jars.read(options.paths("vanilla"));
		PlatformInputs inputs = PlatformInputs.read(options, vanilla);
		HookRules rules = HookRules.parse(options.has("rules") ? Files.readString(options.path("rules"), StandardCharsets.UTF_8) : "",
				options.path("minecraft").toString());
		Platform platform = new Platform(inputs.kind(), vanilla, Jars.read(List.of(options.path("server"))).keySet(), inputs.patched(),
				inputs.platform(), options.path("patches"), rules::game);
		Set<String> byHand = options.has("by-hand") ? AddedMembers.byHand(Files.readString(options.path("by-hand"))) : Set.of();
		AddedMembers.Result result = take(Games.of(platform, inputs.platform(), null, rules), byHand, options.path("patches"));
		AddedMembers.write(options.path("out"), result);
		System.out.println("Members: " + result.listing().get("totals") + " in " + (System.nanoTime() - start) / 1_000_000_000 + " s");
	}

	/**
	 * @param games   what the hooks' generator reads, but for the members
	 * @param patches the platform's patch folder
	 */
	static AddedMembers.Result take(Games games, Set<String> byHand, Path patches) throws IOException {
		Map<String, Set<String>> assumed = everything(games.platform());
		AddedMembers.Result members = AddedMembers.take(games.platform(), byHand, assumed);
		while (true) {
			Games with = games.with(list(members));
			Hooks.Result hooks = Hooks.draft(with, patches);
			Map<String, Set<String>> there = methods(hooks);
			assumed.forEach((type, methods) -> methods.removeIf(method -> !with.members().of(type).contains(method)
					&& !there.getOrDefault(type, Set.of()).contains(method)));
			AddedMembers.Result next = AddedMembers.take(games.platform(), byHand, assumed);
			if (next.listing().equals(members.listing())) {
				explain(members, hooks, games.platform());
				return members;
			}
			members = next;
		}
	}

	private static MemberList list(AddedMembers.Result members) throws IOException {
		try {
			return MemberList.parse(Json.write(members.listing(), false));
		} catch (JsonException e) {
			throw new IllegalStateException("The listing of members can't be read back", e);
		}
	}

	/** The methods and constructors the patched game has and the game lacks, by class. */
	private static Map<String, Set<String>> everything(Platform platform) {
		Map<String, Set<String>> everything = new TreeMap<>();
		platform.vanilla.forEach((path, bytes) -> {
			byte[] patched = platform.patched.get(path);
			if (!path.endsWith(".class") || patched == null) return;
			Set<String> present = new TreeSet<>();
			Games.node(bytes, ClassReader.SKIP_CODE).methods.forEach(method -> present.add(method.name + method.desc));
			ClassNode after = Games.node(patched, ClassReader.SKIP_CODE);
			Set<String> added = new TreeSet<>();
			after.methods.forEach(method -> added.add(method.name + method.desc));
			added.removeAll(present);
			if (!added.isEmpty()) everything.put(after.name, added);
		});
		return everything;
	}

	private static Map<String, Set<String>> methods(Hooks.Result hooks) {
		Map<String, Set<String>> methods = new TreeMap<>();
		for (Object one : (List<?>) hooks.listing().get("classes")) {
			Map<?, ?> entry = (Map<?, ?>) one;
			Set<String> own = methods.computeIfAbsent((String) entry.get("class"), type -> new TreeSet<>());
			for (Object method : (List<?>) entry.get("methods")) own.add((String) ((Map<?, ?>) method).get("method"));
		}
		return methods;
	}

	/** A member left out for needing one that neither has says what the hooks say of it, or else what the members do. */
	@SuppressWarnings("unchecked")
	private static void explain(AddedMembers.Result members, Hooks.Result hooks, Platform platform) {
		Map<String, Causes.Cause> theirs = new TreeMap<>();
		for (Map<String, Object> entry : (List<Map<String, Object>>) hooks.listing().get("left-out")) {
			theirs.put((String) entry.get("key"), new Causes.Cause((String) entry.get("detail"), (String) entry.get("needs")));
		}
		Causes.explain((List<Map<String, Object>>) members.listing().get("left-out"), theirs, Map.of(), platform.patchedGame);
	}
}
