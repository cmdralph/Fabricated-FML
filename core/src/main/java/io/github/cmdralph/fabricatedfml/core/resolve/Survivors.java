package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** The jars still loading, what they offer, and why the others don't. Removing one removes those that require it. */
final class Survivors implements Rules.Mods {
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
	/** Those left out whose dependants are still to follow. */
	private final Deque<Candidate> gone = new ArrayDeque<>();

	/**
	 * @param excluded the jars that are out already, with the reason
	 * @param replaced those that another takes the place of, which may not have all their mods
	 */
	Survivors(List<Candidate> candidates, Environment environment, Names names, Map<Candidate, String> excluded, Map<Candidate, Candidate> replaced) {
		this.environment = environment;
		this.names = names;
		replaced.forEach((candidate, used) -> {
			String cause = instead(candidate, used);
			for (Mod mod : candidate.file().mods()) causes.put(mod.id(), cause);
		});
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

	@Override
	public Present find(String id, String range) {
		Present other = environment.find(id, range);
		if (other != null) return other;
		String version = versions.get(id);
		return version == null ? null : new Present(version, version);
	}

	String cause(String id) {
		return causes.get(id);
	}

	/** Takes out these jars, then every jar requiring a mod that is gone with them. */
	void remove(Map<Candidate, String> failures) {
		failures.forEach((candidate, reason) -> {
			if (alive.remove(candidate)) leave(candidate, reason, reason);
		});
		// The named failures leave first, so that each keeps its own reason.
		while (!gone.isEmpty()) {
			Candidate next = gone.remove();
			for (Mod mod : next.file().mods()) {
				if (find(mod.id(), "") != null) continue;
				for (Need need : requiredBy.getOrDefault(mod.id(), List.of())) {
					if (!alive.remove(need.candidate())) continue;
					String cause = causes.get(mod.id());
					leave(need.candidate(), Rules.disabled(names, need.mod(), mod.id(), cause), cause);
				}
			}
		}
	}

	static String instead(Candidate candidate, Candidate used) {
		return Names.shorten(used.source()) + " is used instead of " + Names.shorten(candidate.source());
	}

	static String bounded(String cause) {
		return cause.length() <= MAX_CAUSE_LENGTH ? cause : cause.substring(0, MAX_CAUSE_LENGTH) + "...";
	}

	private void leave(Candidate candidate, String reason, String cause) {
		for (Mod mod : candidate.file().mods()) versions.remove(mod.id());
		reject(candidate, reason, cause);
	}

	private void reject(Candidate candidate, String reason, String cause) {
		rejected.add(new Rejection(candidate, reason));
		gone.add(candidate);
		for (Mod mod : candidate.file().mods()) causes.put(mod.id(), bounded(cause));
	}
}
