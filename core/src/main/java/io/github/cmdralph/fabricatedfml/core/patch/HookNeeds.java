package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What hooks rely on one another for, such as to take off a stack what another puts on it: the build says in
 * {@link GamePatches#NEEDS} what each relies on. One that relies on a hook that stays the game's stays it too, and one that
 * is loaded for a mixin brings what it relies on.
 */
final class HookNeeds {
	/** Larger than the build writes: the file is its own. */
	private static final int MAX_LENGTH = 1 << 26;

	/** One group a hook relies on, with how many of its hooks are still there. */
	private static final class Group {
		private final String hook;
		private int left;

		private Group(String hook, int left) {
			this.hook = hook;
			this.left = left;
		}
	}

	private HookNeeds() {
	}

	/**
	 * @param clashes what stays the game's for itself, in {@link HookClashes#ORDER}
	 * @return those and, once each, the hooks that rely on them, in the same order; each of these names the mod and the mixin
	 *         of the one that was the last of a group to go
	 */
	static List<HookClashes.Clash> extend(List<HookClashes.Clash> clashes, GamePatches patches) throws IOException {
		// Only a launch that leaves something out has to read what relies on what.
		byte[] file = clashes.isEmpty() ? null : patches.needs();
		if (file == null) return clashes;
		Map<String, List<Group>> groups = byMember(read(file));
		Set<String> gone = new HashSet<>();
		Deque<HookClashes.Clash> queue = new ArrayDeque<>();
		for (HookClashes.Clash clash : clashes) {
			if (gone.add(at(clash))) queue.add(clash);
		}
		List<HookClashes.Clash> all = new ArrayList<>(clashes);
		while (!queue.isEmpty()) {
			HookClashes.Clash clash = queue.poll();
			for (Group group : groups.getOrDefault(at(clash), List.of())) {
				if (--group.left > 0 || !gone.add(group.hook)) continue;
				int split = group.hook.indexOf('#');
				HookClashes.Clash next = new HookClashes.Clash(group.hook.substring(0, split), group.hook.substring(split + 1), clash.mod(),
						clash.mixin(), "it relies on " + at(clash).replace('/', '.').replaceFirst("\\(.*", "") + ", which stays the game's");
				all.add(next);
				queue.add(next);
			}
		}
		all.sort(HookClashes.ORDER);
		return List.copyOf(all);
	}

	/**
	 * What the build's seams have is complete: what the mods hit loads only seams that bring all they rely on. What is
	 * loaded beside them isn't.
	 *
	 * @param hooks hooks that no seam brought, as {@code class#name(args)ret}
	 * @param stays whether a hook stays the game's
	 * @return every hook of each group that those rely on, and so on, as which of them runs can't be told; none that stays
	 *         the game's, or that only such a one relies on
	 */
	static Set<String> reliedOn(Collection<String> hooks, Predicate<String> stays, GamePatches patches) throws IOException {
		byte[] file = hooks.isEmpty() ? null : patches.needs();
		if (file == null) return Set.of();
		Map<String, List<List<String>>> groups = read(file);
		Set<String> relied = new TreeSet<>();
		Deque<String> queue = new ArrayDeque<>(hooks.stream().filter(stays.negate()).toList());
		while (!queue.isEmpty()) {
			for (List<String> group : groups.getOrDefault(queue.poll(), List.of())) {
				for (String member : group) {
					if (!stays.test(member) && relied.add(member)) queue.add(member);
				}
			}
		}
		return relied;
	}

	private static String at(HookClashes.Clash clash) {
		return clash.type() + "#" + clash.method();
	}

	/** @return by hook, the groups it is in, in the file's order */
	private static Map<String, List<Group>> byMember(Map<String, List<List<String>>> needs) {
		Map<String, List<Group>> groups = new HashMap<>();
		needs.forEach((hook, some) -> some.forEach(members -> {
			Group group = new Group(hook, members.size());
			members.forEach(member -> groups.computeIfAbsent(member, key -> new ArrayList<>()).add(group));
		}));
		return groups;
	}

	/** @return by hook, the groups it relies on, in the file's order */
	private static Map<String, List<List<String>>> read(byte[] file) throws IOException {
		try {
			Map<String, List<List<String>>> needs = new LinkedHashMap<>();
			for (Map.Entry<String, Object> entry : Json.parseObject(new String(file, StandardCharsets.UTF_8), MAX_LENGTH).entrySet()) {
				String hook = hook(entry.getKey());
				List<List<String>> groups = new ArrayList<>();
				for (Object one : list(entry.getValue(), hook)) {
					List<String> members = new ArrayList<>();
					for (Object member : list(one, hook)) members.add(hook(member));
					if (members.isEmpty()) throw new JsonException("A group of " + hook + " is empty");
					groups.add(members);
				}
				needs.put(hook, groups);
			}
			return needs;
		} catch (JsonException e) {
			throw new IOException("Can't read " + GamePatches.NEEDS + ": " + e.getMessage(), e);
		}
	}

	private static List<?> list(Object value, String hook) throws JsonException {
		if (value instanceof List<?> list) return list;
		throw new JsonException("What " + hook + " relies on is no list of groups");
	}

	private static String hook(Object name) throws JsonException {
		if (name instanceof String hook && hook.indexOf('#') > 0 && hook.indexOf('#') < hook.length() - 1) return hook;
		throw new JsonException("This is no method: " + name);
	}
}
