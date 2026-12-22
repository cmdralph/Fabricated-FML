package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;

/**
 * The mods that stand in for what another brings or asks for. What is wrong with that one may be their fault: they may
 * have the name of what it was made for and nothing else.
 */
final class Substitutes {
	private final Set<String> loadedIds;
	private final Map<String, Candidate> loaded = new HashMap<>();
	/** By the name of a jar in the mods folder: those whose copy of a library or mod is used in place of its own. */
	private final Map<String, Set<Candidate>> replacing;
	/** By a mod's id: the one that is used, where there is another copy. */
	private final Map<String, Candidate> chosen = new HashMap<>();

	/** @param loadedIds the ids of all mods, those of the resolution and others */
	Substitutes(Resolution resolution, Set<String> loadedIds, Map<String, Set<Candidate>> replacedLibraries) {
		this.loadedIds = loadedIds;
		this.replacing = new HashMap<>(replacedLibraries);
		for (Candidate candidate : resolution.loaded()) {
			for (Mod mod : candidate.file().mods()) loaded.put(mod.id(), candidate);
		}
		// A copy that another takes the place of is only named here.
		resolution.because().forEach((candidate, because) -> {
			for (Mod mod : candidate.file().mods()) {
				Candidate used = loaded.get(mod.id());
				if (used == null || !because.contains(used)) continue;
				chosen.put(mod.id(), used);
				replacing.computeIfAbsent(candidate.jar(), jar -> new HashSet<>()).add(used);
			}
		});
	}

	Set<Candidate> of(Candidate candidate) {
		Set<Candidate> all = new HashSet<>(replacing.getOrDefault(candidate.jar(), Set.of()));
		for (Mod mod : candidate.file().mods()) {
			for (Dependency dependency : mod.dependencies()) all.add(chosen.get(dependency.id()));
		}
		MixinConfigs.applied(candidate.file(), loadedIds).forEach(config -> config.requiredMods().forEach(id -> all.add(loaded.get(id))));
		all.remove(null);
		all.remove(candidate);
		return all;
	}
}
