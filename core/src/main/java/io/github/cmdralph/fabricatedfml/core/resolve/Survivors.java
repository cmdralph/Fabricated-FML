package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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

	/**
	 * @param version as it is compared
	 * @param shown   as the player knows it
	 * @param from    the jar it is in; null for what is there anyway
	 */
	record Present(String version, String shown, Candidate from) {
	}

	private record Need(Candidate candidate, Mod mod) {
	}

	final Environment environment;
	final Names names;
	private final Set<Candidate> alive = new LinkedHashSet<>();
	private final Map<String, Present> mods = new HashMap<>();
	private final Map<String, List<Need>> requiredBy = new HashMap<>();
	/** By the id of a mod that doesn't load: what is at the root of it. */
	private final Map<String, Fault> causes = new HashMap<>();
	private final List<Rejection> rejected = new ArrayList<>();
	private final Map<Candidate, Set<Candidate>> because;
	/** The ids that a jar which is out on account of others has too: without those others it may be another jar's mod. */
	private final Set<String> contested = new HashSet<>();

	/**
	 * @param excluded the jars that are out already
	 * @param because  those that are out on account of others, among the excluded or not, with these others
	 */
	Survivors(List<Candidate> candidates, Environment environment, Names names, Map<Candidate, Fault> excluded, Map<Candidate, Set<Candidate>> because) {
		this.environment = environment;
		this.names = names;
		this.because = new HashMap<>(because);
		because.keySet().forEach(this::contest);
		excluded.forEach((candidate, fault) -> reject(candidate, fault, fault));
		for (Candidate candidate : candidates) {
			alive.add(candidate);
			for (Mod mod : candidate.file().mods()) {
				mods.put(mod.id(), new Present(mod.version(), mod.version(), candidate));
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

	/** For each jar that is left out on account of others, also through one it requires: those others. */
	Map<Candidate, Set<Candidate>> because() {
		return because;
	}

	/** The mod with this id that is there, or null; its version is the one to compare with {@code range}. */
	Present find(String id, String range) {
		String provided = environment.provided().get(id);
		if (provided != null) return new Present(provided, provided, null);
		String fabric = environment.fabric().get(id);
		return fabric == null ? mods.get(id) : new Present(Environment.compared(fabric, range), fabric, null);
	}

	/** Whether the id may be another jar's if the one that has it weren't there. */
	boolean isContested(String id) {
		return contested.contains(id);
	}

	Fault cause(String id) {
		return causes.get(id);
	}

	/** Takes out these jars, then every jar requiring a mod that is gone with them. */
	void remove(Map<Candidate, Fault> failures) {
		ArrayDeque<Candidate> gone = new ArrayDeque<>();
		failures.forEach((candidate, fault) -> {
			if (alive.remove(candidate)) {
				reject(candidate, fault, fault);
				gone.add(candidate);
			}
		});
		// The named failures leave first, so that each keeps its own reason.
		while (!gone.isEmpty()) {
			Candidate next = gone.remove();
			for (Mod mod : next.file().mods()) mods.remove(mod.id());
			for (Mod mod : next.file().mods()) {
				if (find(mod.id(), "") != null) continue;
				for (Need need : requiredBy.getOrDefault(mod.id(), List.of())) {
					if (!alive.remove(need.candidate())) continue;
					Fault cause = causes.get(mod.id());
					if (isContested(mod.id())) cause = new Fault(cause.reason(), with(cause.because(), next));
					reject(need.candidate(), disabledDependency(need.mod(), mod.id(), cause), cause);
					gone.add(need.candidate());
				}
			}
		}
	}

	Fault disabledDependency(Mod mod, String dependency, Fault cause) {
		return new Fault(names.label(mod.id()) + " needs " + names.label(dependency) + ", which is disabled: " + cause.reason(), cause.because());
	}

	private void reject(Candidate candidate, Fault fault, Fault cause) {
		rejected.add(new Rejection(candidate, fault.reason()));
		if (!fault.because().isEmpty()) {
			because.put(candidate, fault.because());
			contest(candidate);
		}
		String reason = cause.reason();
		Fault bounded = reason.length() <= MAX_CAUSE_LENGTH ? cause : new Fault(reason.substring(0, MAX_CAUSE_LENGTH) + "...", cause.because());
		// Of several jars with the id, each that is out on account of others may be the one that comes back.
		for (Mod mod : candidate.file().mods()) {
			causes.merge(mod.id(), bounded, (old, last) -> old.because().isEmpty() ? last : last.because().isEmpty() ? new Fault(last.reason(), old.because()) : last);
		}
	}

	private void contest(Candidate candidate) {
		for (Mod mod : candidate.file().mods()) contested.add(mod.id());
	}

	private static Set<Candidate> with(Set<Candidate> some, Candidate another) {
		Set<Candidate> all = new HashSet<>(some);
		all.add(another);
		return all;
	}
}
