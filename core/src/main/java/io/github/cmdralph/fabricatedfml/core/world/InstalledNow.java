package io.github.cmdralph.fabricatedfml.core.world;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;

/**
 * What a launch loads, as far as a world cares.
 *
 * @param mods     the translated mods, by id
 * @param disabled why the mods that are installed but don't load don't, by id
 * @param fabric   the ids of the Fabric mods, which may stand in for one of the platform's; one with a dash is there with
 *                 an underscore too, as the resolver has it
 * @param unread   jars that can't be used and whose mods aren't known, each with the reason
 * @param partial  the ids of the mods that load without a jar they bundle, since that one is unread
 */
public record InstalledNow(Map<String, WorldRecord.Mod> mods, Map<String, String> disabled, Set<String> fabric, List<String> unread,
		Set<String> partial) {
	public InstalledNow {
		mods = Map.copyOf(mods);
		disabled = Map.copyOf(disabled);
		Set<String> both = new HashSet<>(fabric);
		for (String id : fabric) both.add(id.replace('-', '_'));
		fabric = Set.copyOf(both);
		unread = List.copyOf(unread);
		partial = Set.copyOf(partial);
	}

	/** The same with these Fabric mods. */
	public InstalledNow with(Set<String> fabricIds) {
		return new InstalledNow(mods, disabled, fabricIds, unread, partial);
	}

	/** The same, but for this mod, which was to load and doesn't. */
	public InstalledNow without(String id, String reason) {
		Map<String, WorldRecord.Mod> loading = new LinkedHashMap<>(mods);
		Map<String, String> why = new LinkedHashMap<>(disabled);
		if (loading.remove(id) != null) why.put(id, reason);
		return new InstalledNow(loading, why, fabric, unread, partial);
	}

	/** Without Fabric mods, which {@link #with} adds. */
	public static InstalledNow of(List<Candidate> loaded, List<Rejection> disabled, List<Discovery.Refused> refused) {
		Map<String, WorldRecord.Mod> mods = new LinkedHashMap<>();
		for (Candidate candidate : loaded) {
			for (ModFile.Mod mod : candidate.file().mods()) mods.put(mod.id(), new WorldRecord.Mod(mod.name(), mod.version(), holder(candidate.source(), loaded)));
		}
		Map<String, String> reasons = new LinkedHashMap<>();
		for (Rejection rejection : disabled) {
			for (ModFile.Mod mod : rejection.candidate().file().mods()) reasons.putIfAbsent(mod.id(), rejection.reason());
		}
		List<String> unread = new ArrayList<>();
		Set<String> partial = new HashSet<>();
		for (Discovery.Refused jar : refused) {
			for (Candidate known : jar.known()) known.file().mods().forEach(mod -> reasons.putIfAbsent(mod.id(), jar.reason()));
			if (jar.known().isEmpty()) unread.add(jar.file() + ": " + jar.reason());
			partial.add(holder(jar.file(), loaded));
		}
		return new InstalledNow(mods, reasons, Set.of(), unread, partial);
	}

	/** The mod whose jar brought a bundled one along, or nothing. */
	private static String holder(String source, List<Candidate> loaded) {
		return loaded.stream().filter(one -> !one.nested() && source.startsWith(one.source() + " > ")).findFirst()
				.map(one -> one.file().first().id()).orElse("");
	}

	boolean has(String id) {
		return mods.containsKey(id) || fabric.contains(id) || fabric.contains(FabricMetadata.fabricId(id));
	}
}
