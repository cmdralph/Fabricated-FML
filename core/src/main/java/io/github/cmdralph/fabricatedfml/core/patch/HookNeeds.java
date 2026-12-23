package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The hooks that rely on one that stays the game's, such as what takes off a stack what the other puts on it: they stay the
 * game's with it, and so on. The build says in {@link GamePatches#NEEDS} what each relies on.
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
		Map<String, List<Group>> groups = read(file);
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

	private static String at(HookClashes.Clash clash) {
		return clash.type() + "#" + clash.method();
	}

	/** @return by hook, the groups it is in, in the file's order */
	private static Map<String, List<Group>> read(byte[] file) throws IOException {
		try {
			Map<String, List<Group>> groups = new HashMap<>();
			for (Map.Entry<String, Object> entry : Json.parseObject(new String(file, StandardCharsets.UTF_8), MAX_LENGTH).entrySet()) {
				String hook = hook(entry.getKey());
				for (Object one : list(entry.getValue(), hook)) {
					List<?> members = list(one, hook);
					if (members.isEmpty()) throw new JsonException("A group of " + hook + " is empty");
					Group group = new Group(hook, members.size());
					for (Object member : members) groups.computeIfAbsent(hook(member), key -> new ArrayList<>()).add(group);
				}
			}
			return groups;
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
