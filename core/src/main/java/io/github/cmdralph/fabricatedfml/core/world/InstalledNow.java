package io.github.cmdralph.fabricatedfml.core.world;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;

/**
 * What a launch loads, as far as a world cares.
 *
 * @param mods     the translated mods, by id
 * @param disabled why the mods that are installed but don't load don't, by id
 * @param fabric   the ids of the Fabric mods, which may stand in for one of the platform's; one with a dash is there with
 *                 an underscore too, as the resolver has it
 */
public record InstalledNow(Map<String, WorldRecord.Mod> mods, Map<String, String> disabled, Set<String> fabric) {
	public InstalledNow {
		mods = Map.copyOf(mods);
		disabled = Map.copyOf(disabled);
		Set<String> both = new HashSet<>(fabric);
		for (String id : fabric) both.add(id.replace('-', '_'));
		fabric = Set.copyOf(both);
	}

	public static InstalledNow of(List<Candidate> loaded, List<Rejection> disabled, Set<String> fabric) {
		Map<String, WorldRecord.Mod> mods = new LinkedHashMap<>();
		for (Candidate candidate : loaded) {
			for (ModFile.Mod mod : candidate.file().mods()) mods.put(mod.id(), new WorldRecord.Mod(mod.name(), mod.version(), holder(candidate, loaded)));
		}
		Map<String, String> reasons = new LinkedHashMap<>();
		for (Rejection rejection : disabled) {
			for (ModFile.Mod mod : rejection.candidate().file().mods()) reasons.putIfAbsent(mod.id(), rejection.reason());
		}
		return new InstalledNow(mods, reasons, fabric);
	}

	/** The mod whose jar brought a bundled one along, or nothing. */
	private static String holder(Candidate bundled, List<Candidate> loaded) {
		if (!bundled.nested()) return "";
		return loaded.stream().filter(one -> !one.nested() && bundled.source().startsWith(one.source() + " > ")).findFirst()
				.map(one -> one.file().first().id()).orElse("");
	}

	boolean has(String id) {
		return mods.containsKey(id) || fabric.contains(id) || fabric.contains(FabricMetadata.fabricId(id));
	}
}
