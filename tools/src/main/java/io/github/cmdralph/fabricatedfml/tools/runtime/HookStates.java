package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * Which generated hooks of a class can be there when a mixin of ours is applied. Those of the seams without triggers always
 * are, and those of every seam that lists the mixin's config. Any other comes where an installed mod needs it, one at a time
 * or all together, as a mod with a mixin into the class makes them.
 */
final class HookStates {
	/** More than the build writes: the file is its own. */
	private static final int MAX_LENGTH = 1 << 26;

	/** @param hooks the methods that have their hook, or null for the game as it is without a mod of the platform's */
	record State(Set<String> hooks) {
		static final State PLAIN = new State(null);
	}

	private final List<Seams.Seam> seams;
	private final GamePatches patches;
	/** By hook as {@code class#method}, the groups of hooks of each of which one has to be there. */
	private final Map<String, List<List<String>>> needs = new LinkedHashMap<>();

	/**
	 * @param seams all seams that ship, generated and our own
	 * @param needs what {@link GamePatches#NEEDS} says, or null
	 */
	HookStates(List<Seams.Seam> seams, GamePatches patches, byte[] needs) throws JsonException {
		this.seams = seams;
		this.patches = patches;
		if (needs == null) return;
		Json.parseObject(new String(needs, StandardCharsets.UTF_8), MAX_LENGTH).forEach((hook, groups) -> {
			List<List<String>> read = new ArrayList<>();
			for (Object group : (List<?>) groups) read.add(((List<?>) group).stream().map(String::valueOf).toList());
			this.needs.put(hook, read);
		});
	}

	/** The hooks of a class that are there whenever a mixin of this config is applied. */
	Set<String> certain(ShippedMixins.Config config, String type) throws IOException {
		Set<String> certain = new TreeSet<>();
		Set<String> ofConfig = null;
		for (Seams.Seam seam : seams) {
			Set<String> methods = seam.methods().getOrDefault(type, Set.of());
			if (seam.triggers().isEmpty()) certain.addAll(methods);
			else if (config != null && seam.configs().contains(config.name())) {
				if (ofConfig == null) ofConfig = new TreeSet<>(methods);
				else ofConfig.retainAll(methods);
			}
		}
		if (ofConfig != null) certain.addAll(ofConfig);
		certain.retainAll(patches.hooks(type));
		return certain;
	}

	/**
	 * The states the class can be in for a mixin of a config: first with the certain hooks alone, then with all, and with each
	 * other hook the only one there or the only one missing.
	 */
	List<State> states(ShippedMixins.Config config, String type) throws IOException {
		Set<String> certain = certain(config, type);
		Set<String> all = new TreeSet<>(patches.hooks(type));
		Set<Set<String>> states = new LinkedHashSet<>();
		states.add(certain);
		states.add(all);
		for (String hook : all) {
			if (certain.contains(hook)) continue;
			Set<String> with = new TreeSet<>(certain);
			with.add(hook);
			bring(type, with);
			states.add(with);
			Set<String> without = new TreeSet<>(all);
			without.remove(hook);
			drop(type, without);
			states.add(without);
		}
		return states.stream().map(State::new).toList();
	}

	/**
	 * The hooks of any classes, as {@code class#method}, that can be there together while some stay the game's. A launch takes
	 * the hooks of a seam together, so these are those of every seam that has none of the ones left out, and whose hooks each
	 * still have one of every group they rely on.
	 *
	 * @param all  the hooks there are
	 * @param left those that are not to be there
	 */
	Set<String> without(Set<String> all, Set<String> left) {
		List<Set<String>> there = new ArrayList<>();
		for (Seams.Seam seam : seams) {
			Set<String> hooks = hooks(seam, all);
			if (hooks.stream().noneMatch(left::contains)) there.add(hooks);
		}
		while (true) {
			Set<String> on = there.stream().flatMap(Set::stream).collect(Collectors.toCollection(TreeSet::new));
			boolean lost = there.removeIf(seam -> seam.stream().anyMatch(hook -> needs.getOrDefault(hook, List.of()).stream()
					.anyMatch(group -> group.stream().allMatch(member -> all.contains(member) && !on.contains(member)))));
			if (!lost) return on;
		}
	}

	/** The hooks that come when a mod's code uses one of these members, each as {@code class.name} or with its descriptor. */
	Set<String> used(Set<String> all, Set<String> members) {
		Set<String> used = new TreeSet<>();
		for (Seams.Seam seam : seams) {
			if (seam.triggers().stream().anyMatch(members::contains)) used.addAll(hooks(seam, all));
		}
		return used;
	}

	/** The hooks of each seam that lists a config, one of which has to be there for the config to be. */
	List<Set<String>> of(String config, Set<String> all) {
		return seams.stream().filter(seam -> seam.configs().contains(config)).map(seam -> hooks(seam, all)).toList();
	}

	private static Set<String> hooks(Seams.Seam seam, Set<String> all) {
		Set<String> hooks = new TreeSet<>();
		seam.methods().forEach((type, methods) -> {
			for (String method : methods) {
				if (all.contains(type + "#" + method)) hooks.add(type + "#" + method);
			}
		});
		return hooks;
	}

	/** Adds the hooks of the class that those rely on. */
	private void bring(String type, Set<String> hooks) {
		String prefix = type + "#";
		List<String> pending = new ArrayList<>(hooks);
		while (!pending.isEmpty()) {
			for (List<String> group : needs.getOrDefault(prefix + pending.remove(pending.size() - 1), List.of())) {
				for (String member : group) {
					String method = member.startsWith(prefix) ? member.substring(prefix.length()) : null;
					if (method != null && hooks.add(method)) pending.add(method);
				}
			}
		}
	}

	/** Takes away the hooks of the class that have lost all that they rely on, in one of their groups. */
	private void drop(String type, Set<String> hooks) throws IOException {
		Set<String> all = patches.hooks(type);
		String prefix = type + "#";
		boolean changed = true;
		while (changed) {
			changed = hooks.removeIf(hook -> needs.getOrDefault(prefix + hook, List.of()).stream().anyMatch(group -> group.stream()
					.allMatch(member -> member.startsWith(prefix) && all.contains(member.substring(prefix.length()))
							&& !hooks.contains(member.substring(prefix.length())))));
		}
	}

	/**
	 * Says in which of the states something is wrong: nothing where it is in all of them.
	 *
	 * @param states all that were looked at
	 * @param wrong  those of them in which it is
	 */
	static String where(List<State> states, List<State> wrong) {
		if (wrong.size() == states.size()) return "";
		boolean hasPlain = states.contains(State.PLAIN);
		if (hasPlain && wrong.equals(List.of(State.PLAIN))) return " [only with no mod of the platform's installed]";
		List<State> patched = states.stream().filter(state -> state != State.PLAIN).toList();
		if (hasPlain && !wrong.contains(State.PLAIN) && wrong.size() == patched.size()) return " [only with a mod of the platform's installed]";
		boolean isThereWithout = wrong.contains(patched.get(0));
		// The hooks that tell it: each state that has one of them is wrong, or for one that mends it, none is.
		String hooks = patched.stream().flatMap(state -> state.hooks().stream()).distinct()
				.filter(hook -> patched.stream().filter(state -> state.hooks().contains(hook)).allMatch(state -> wrong.contains(state) != isThereWithout))
				.sorted().collect(Collectors.joining(" or "));
		if (isThereWithout) return hooks.isEmpty() ? " [where hooks of the class are left out]" : " [where the hook of " + hooks + " is left out]";
		return hooks.isEmpty() ? " [only with several of the class's hooks]" : " [with the hook of " + hooks + "]";
	}
}
