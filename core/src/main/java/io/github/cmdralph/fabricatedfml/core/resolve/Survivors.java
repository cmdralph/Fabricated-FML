package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** The jars still loading, what they offer, and why the others don't. Removing one removes those that require it. */
final class Survivors {
	private static final int MAX_CAUSE_LENGTH = 500;

	/** A mod's version as it is compared and as the player knows it. */
	record Present(String version, String shown) {
	}

	private record Need(Candidate candidate, Mod mod) {
	}

	final Environment environment;
	final Names names;
	private final Set<Candidate> alive = new LinkedHashSet<>();
	private final Map<String, String> versions = new HashMap<>();
	private final Map<String, List<Need>> requiredBy = new HashMap<>();
	/** By the id of a mod that doesn't load: the reason at the root of it. */
	private final Map<String, String> causes = new HashMap<>();
	private final List<Rejection> rejected = new ArrayList<>();

	Survivors(List<Candidate> candidates, Environment environment, Names names, Map<Candidate, String> excluded) {
		this.environment = environment;
		this.names = names;
		excluded.forEach((candidate, reason) -> reject(candidate, reason, reason));
		for (Candidate candidate : candidates) {
			alive.add(candidate);
			for (Mod mod : candidate.file().mods()) {
				versions.put(mod.id(), mod.version());
				for (Dependency dependency : mod.dependencies()) {
					if (dependency.type() == Type.REQUIRED && dependency.side().includes(environment.client())) {
						requiredBy.computeIfAbsent(dependency.id(), id -> new ArrayList<>()).add(new Need(candidate, mod));
					}
				}
			}
		}
	}

	Set<Candidate> alive() {
		return alive;
	}

	List<Rejection> rejected() {
		return rejected;
	}

	/** The mod with this id that is there, or null. */
	Present find(String id) {
		String provided = environment.provided().get(id);
		if (provided != null) return new Present(provided, provided);
		String fabric = environment.fabric().get(id);
		if (fabric != null) {
			// Fabric's versions are semantic ones, where what follows a plus doesn't count.
			int build = fabric.indexOf('+');
			return new Present(build < 0 ? fabric : fabric.substring(0, build), fabric);
		}
		String version = versions.get(id);
		return version == null ? null : new Present(version, version);
	}

	String cause(String id) {
		return causes.get(id);
	}

	/** Takes out these jars, then every jar requiring a mod that is gone with them. */
	void remove(Map<Candidate, String> failures) {
		ArrayDeque<Candidate> gone = new ArrayDeque<>();
		failures.forEach((candidate, reason) -> {
			if (alive.remove(candidate)) {
				reject(candidate, reason, reason);
				gone.add(candidate);
			}
		});
		// The named failures leave first, so that each keeps its own reason.
		while (!gone.isEmpty()) {
			Candidate next = gone.remove();
			for (Mod mod : next.file().mods()) versions.remove(mod.id());
			for (Mod mod : next.file().mods()) {
				if (find(mod.id()) != null) continue;
				for (Need need : requiredBy.getOrDefault(mod.id(), List.of())) {
					if (!alive.remove(need.candidate())) continue;
					String cause = causes.get(mod.id());
					reject(need.candidate(), disabledDependency(need.mod(), mod.id(), cause), cause);
					gone.add(need.candidate());
				}
			}
		}
	}

	String disabledDependency(Mod mod, String dependency, String cause) {
		return names.label(mod.id()) + " needs " + names.label(dependency) + ", which is disabled: " + cause;
	}

	private void reject(Candidate candidate, String reason, String cause) {
		rejected.add(new Rejection(candidate, reason));
		String bounded = cause.length() <= MAX_CAUSE_LENGTH ? cause : cause.substring(0, MAX_CAUSE_LENGTH) + "...";
		for (Mod mod : candidate.file().mods()) causes.put(mod.id(), bounded);
	}
}
