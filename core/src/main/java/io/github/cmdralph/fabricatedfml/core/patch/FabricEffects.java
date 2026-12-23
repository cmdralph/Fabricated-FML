package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.WatchedSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/**
 * What the installed Fabric mods do to the game: the methods that have to stay the game's for their mixins, and what those
 * mixins add to it. Both take a look at the game, so they are kept and only found anew when something changes.
 *
 * @param additions as {@link InstalledMods#additions}
 * @param clashes   as {@link HookClashes#find}
 */
public record FabricEffects(Map<String, List<String>> additions, List<HookClashes.Clash> clashes) {
	/** Throws where something that was read could not be, so that what follows from it isn't kept. */
	@FunctionalInterface
	public interface Reads {
		void check() throws IOException;
	}

	/** The methods that stay the game's, by class. */
	public Map<String, Set<String>> kept() {
		return HookClashes.kept(clashes);
	}

	/**
	 * @param name   what the cache keeps this under, which has to change with all that could change it; null to keep none
	 * @param game   the game's classes before any change of ours
	 * @param others the libraries and the mods
	 */
	public static FabricEffects of(TranslationCache cache, String name, List<Installed> mods, ClassBytesSource game, ClassBytesSource others,
			GamePatches patches, boolean client, Reads reads) throws IOException {
		TranslationCache.Entry known = name == null ? null : cache.lookup(name).orElse(null);
		if (known != null && known.metadata().get("additions") instanceof Map<?, ?> additions
				&& known.metadata().get("clashes") instanceof List<?> clashes) {
			return new FabricEffects(additions(additions), clashes(clashes));
		}
		WatchedSource classes = new WatchedSource(game);
		WatchedSource rest = new WatchedSource(others);
		List<HookClashes.Clash> clashes = HookClashes.find(mods, classes, patches, client);
		ClassBytesSource patched = patches.over(classes, HookClashes.kept(clashes));
		Map<String, List<String>> additions = InstalledMods.additions(mods, new ClassIndex(patched.or(rest)), client);
		classes.check();
		rest.check();
		reads.check();
		if (name != null) {
			Map<String, Object> metadata = new LinkedHashMap<>();
			metadata.put("additions", new TreeMap<>(additions));
			metadata.put("clashes", clashes.stream()
					.map(clash -> List.of(clash.type(), clash.method(), clash.mod(), clash.mixin(), clash.reason())).toList());
			cache.store(name, Map.of(), metadata);
		}
		return new FabricEffects(additions, clashes);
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
