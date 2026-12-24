package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The hooks without which no mod of the platform's can work, as those that start a server's part of it. Another hook that
 * a Fabric mod's mixin keeps out is left out with a warning; one of these ends the launch, which names the Fabric mod.
 * The platform file lists them as {@code requiredHooks}, each as {@code class#name(args)ret}; it may list none.
 */
public final class RequiredHooks {
	private final Set<String> hooks;

	private RequiredHooks(Set<String> hooks) {
		this.hooks = Set.copyOf(hooks);
	}

	public static RequiredHooks parse(String platformFile) throws JsonException {
		Object listed = Json.parseObject(platformFile).getOrDefault("requiredHooks", List.of());
		if (!(listed instanceof List<?> values)) throw new JsonException("The platform file's requiredHooks is no list");
		Set<String> hooks = new TreeSet<>();
		for (Object value : values) hooks.add(String.valueOf(value));
		return new RequiredHooks(hooks);
	}

	/**
	 * @param clashes what stays the game's for Fabric mods' mixins
	 * @return what to tell the player where a required hook is among it, else nothing
	 */
	public Optional<String> refusal(List<HookClashes.Clash> clashes, String platform) {
		Map<String, Set<String>> mods = new LinkedHashMap<>();
		for (HookClashes.Clash clash : clashes) {
			if (!hooks.contains(clash.type() + "#" + clash.method())) continue;
			mods.computeIfAbsent(clash.mod(), mod -> new TreeSet<>()).add(clash.type().replace('/', '.') + "." + clash.method());
		}
		if (mods.isEmpty()) return Optional.empty();
		return Optional.of(mods.entrySet().stream().map(mod -> "The Fabric mod " + mod.getKey() + " changes the game where " + platform
				+ " must: " + String.join(", ", new ArrayList<>(mod.getValue()))).collect(Collectors.joining("\n"))
				+ "\nWithout these changes no " + platform + " mod works. Remove the Fabric mod named, or the " + platform + " mods.");
	}
}
