package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.WatchedSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/**
 * What the installed Fabric mods do to the game: the methods that have to stay the game's for their mixins, and what those
 * mixins add to it. Both take a look at the game, so they are kept and only found anew when something changes, as is what
 * else of the game's hooks the mods can't be checked against.
 *
 * @param additions as {@link InstalledMods#additions}
 * @param clashes   as {@link HookClashes#find}
 * @param brought   as {@link GamePatches#without} takes it
 * @param hidden    as {@link GamePatches#covering} takes it
 * @param lost      the hooks that rely on one that patching refuses, by class
 */
public record FabricEffects(Map<String, List<String>> additions, List<HookClashes.Clash> clashes, Map<String, Set<String>> brought,
		Map<String, Map<String, String>> hidden, Map<String, Set<String>> lost) {
	/** Throws where something that was read could not be, so that what follows from it isn't kept. */
	@FunctionalInterface
	public interface Reads {
		void check() throws IOException;
	}

	/** The methods that stay the game's for the mods, by class. */
	public Map<String, Set<String>> kept() {
		return HookClashes.kept(clashes);
	}

	/** The hooks to leave out of the classes the mods are checked against, by class: {@link #kept} and {@link #lost}. */
	public Map<String, Set<String>> gone() {
		Map<String, Set<String>> gone = kept();
		lost.forEach((type, methods) -> gone.computeIfAbsent(type, key -> new TreeSet<>()).addAll(methods));
		return gone;
	}

	/**
	 * @param name   what the cache keeps this under, which has to change with all that could change it but the rules the mods'
	 *               mixins go by; null to keep none
	 * @param game   the game's classes before any change of ours
	 * @param others the libraries and the mods
	 */
	public static FabricEffects of(TranslationCache cache, String name, List<Installed> mods, ClassBytesSource game, ClassBytesSource others,
			GamePatches patches, boolean client, Reads reads) throws IOException {
		// Loader's dependency overrides change those rules without changing a jar.
		List<String> levels = mods.stream().map(mod -> mod.name() + " " + mod.mixinLevel()).sorted().toList();
		String entry = name == null ? null : TranslationCache.entryName(name, Hashing.sha256(Json.write(levels, false)));
		TranslationCache.Entry known = entry == null ? null : cache.lookup(entry).orElse(null);
		if (known != null && known.metadata().get("additions") instanceof Map<?, ?> additions
				&& known.metadata().get("clashes") instanceof List<?> clashes && known.metadata().get("brought") instanceof Map<?, ?> brought
				&& known.metadata().get("hidden") instanceof Map<?, ?> hidden && known.metadata().get("lost") instanceof Map<?, ?> lost) {
			return new FabricEffects(additions(additions), clashes(clashes), methods(brought), hidden(hidden), methods(lost));
		}
		WatchedSource classes = new WatchedSource(game);
		WatchedSource rest = new WatchedSource(others);
		Map<String, Set<String>> brought = HookClashes.brought(mods, classes, rest, patches, client);
		Map<String, Map<String, String>> hidden = HiddenDefaults.find(mods, classes, rest, patches, client);
		GamePatches ours = patches.without(brought).covering(hidden);
		List<HookClashes.Clash> clashes = HookClashes.find(mods, classes, rest, ours, client);
		Map<String, Set<String>> kept = HookClashes.kept(clashes);
		Map<String, Set<String>> lost = PatchedGame.lostToRefused(ours, classes, kept);
		ClassBytesSource patched = ours.over(classes, kept);
		Map<String, List<String>> additions = InstalledMods.additions(mods, new ClassIndex(patched.or(rest)), client);
		classes.check();
		rest.check();
		reads.check();
		if (entry != null) {
			Map<String, Object> metadata = new LinkedHashMap<>();
			metadata.put("additions", new TreeMap<>(additions));
			metadata.put("clashes", clashes.stream()
					.map(clash -> List.of(clash.type(), clash.method(), clash.mod(), clash.mixin(), clash.reason())).toList());
			metadata.put("brought", lists(brought));
			metadata.put("hidden", hidden);
			metadata.put("lost", lists(lost));
			cache.store(entry, Map.of(), metadata);
		}
		return new FabricEffects(additions, clashes, brought, hidden, lost);
	}

	private static Map<String, Object> lists(Map<String, Set<String>> methods) {
		Map<String, Object> lists = new TreeMap<>();
		methods.forEach((type, some) -> lists.put(type, List.copyOf(some)));
		return lists;
	}

	private static Map<String, Set<String>> methods(Map<?, ?> json) {
		Map<String, Set<String>> methods = new TreeMap<>();
		additions(json).forEach((type, some) -> methods.put(type, new TreeSet<>(some)));
		return methods;
	}

	private static Map<String, Map<String, String>> hidden(Map<?, ?> json) {
		Map<String, Map<String, String>> hidden = new TreeMap<>();
		json.forEach((type, methods) -> {
			if (!(methods instanceof Map<?, ?> all)) return;
			Map<String, String> own = hidden.computeIfAbsent(String.valueOf(type), key -> new TreeMap<>());
			all.forEach((method, from) -> own.put(String.valueOf(method), String.valueOf(from)));
		});
		return hidden;
	}

	private static Map<String, List<String>> additions(Map<?, ?> json) {
		Map<String, List<String>> additions = new HashMap<>();
		json.forEach((target, members) -> {
			if (members instanceof List<?> list) additions.put(String.valueOf(target), new ArrayList<>(list.stream().map(String::valueOf).toList()));
		});
		return additions;
	}

	private static List<HookClashes.Clash> clashes(List<?> json) {
		return json.stream().map(one -> {
			List<?> fields = (List<?>) one;
			return new HookClashes.Clash(String.valueOf(fields.get(0)), String.valueOf(fields.get(1)), String.valueOf(fields.get(2)),
					String.valueOf(fields.get(3)), String.valueOf(fields.get(4)));
		}).toList();
	}
}
