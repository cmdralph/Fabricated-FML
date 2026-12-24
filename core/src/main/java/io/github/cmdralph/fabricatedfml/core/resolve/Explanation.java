package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/**
 * Why each jar that isn't there can't be loaded beside those that are. What came up while they were sorted out doesn't
 * tell: it may be about jars that were there for a while only.
 */
final class Explanation {
	/** How many jars are looked at one by one for a circle in the load order. */
	private static final int MAX_TRIED = 64;
	/** How often a wish is held against a mod. For those that are left the resolver has a reason, if a less exact one. */
	private static final int MAX_COMPARISONS = 100_000;
	private static final int MAX_NAMED = 3;

	private record Need(Candidate candidate, Mod mod, Dependency dependency) {
	}

	private final List<Candidate> loaded;
	private final List<Candidate> out;
	/** What is there besides the mods that load, and besides any others. */
	private final Environment environment;
	private final Function<Collection<Candidate>, Environment> with;
	private final Names names;
	private final Releases releases;
	private final Map<String, Candidate> owners = new HashMap<>();
	private final Map<String, List<Need>> asked = new HashMap<>();
	/** The ids that those that are there require. */
	private final Set<String> required = new HashSet<>();
	/** Those that would be there by the id of a mod they bring. */
	private final Map<String, List<Candidate>> providers = new HashMap<>();
	private final Map<String, List<Need>> missed = new HashMap<>();
	private final Map<Candidate, String> reasons = new LinkedHashMap<>();
	private final Map<Candidate, Candidate> replaced = new LinkedHashMap<>();
	private final Map<Candidate, String> refused;
	private final Map<Candidate, String> causes = new HashMap<>();
	private final Deque<Candidate> open = new ArrayDeque<>();
	private int comparisons;

	/**
	 * @param out     the others, in the order they are told of
	 * @param refused the mods of jars that can't be used at all, with the reason; they aren't among the others
	 */
	Explanation(List<Candidate> loaded, List<Candidate> out, Map<Candidate, String> refused, Function<Collection<Candidate>, Environment> with,
			Names names, Releases releases) {
		this.loaded = loaded;
		this.out = out;
		this.refused = refused;
		this.with = with;
		this.environment = with.apply(loaded);
		this.names = names;
		this.releases = releases;
		for (Candidate candidate : loaded) {
			for (Mod mod : candidate.file().mods()) {
				owners.put(mod.id(), candidate);
				for (Dependency dependency : mod.dependencies()) {
					if (!counts(dependency)) continue;
					asked.computeIfAbsent(dependency.id(), id -> new ArrayList<>()).add(new Need(candidate, mod, dependency));
					if (dependency.type() == Type.REQUIRED) required.add(dependency.id());
				}
			}
		}
		Stream.concat(out.stream(), refused.keySet().stream()).forEach(candidate -> {
			for (Mod mod : candidate.file().mods()) providers.computeIfAbsent(mod.id(), id -> new ArrayList<>()).add(candidate);
		});
	}

	private boolean counts(Dependency dependency) {
		return dependency.type() != Type.DISCOURAGED && dependency.side().includes(environment.client());
	}

	/**
	 * @param unusable what is wrong with some of them, whatever else is there
	 * @param faults   what was found wrong with others beside those that are there
	 * @param unsure   what was found wrong with others beside mods that may not be there
	 */
	void explain(Map<Candidate, String> unusable, Map<Candidate, String> faults, Map<Candidate, String> unsure) {
		for (Candidate candidate : out) {
			String reason = unusable.get(candidate);
			if (reason == null) reason = Resolver.unusable(candidate, with.apply(and(List.of(candidate))), names);
			Candidate copy = copy(candidate);
			if (reason != null) give(candidate, reason);
			else if (copy != null && !Resolver.isNewer(candidate, copy, releases)) replace(candidate, copy);
			else if (faults.containsKey(candidate)) give(candidate, faults.get(candidate));
			else given(candidate, beside(candidate, copy));
		}
		refused.forEach(this::gone);
		follow();
		List<Candidate> left = left().stream().filter(candidate -> leftover(candidate) == null).toList();
		if (left.size() <= MAX_TRIED) left.forEach(candidate -> given(candidate, circle(candidate)));
		follow();
		together(left(), unsure);
	}

	Map<Candidate, String> reasons() {
		return reasons;
	}

	/** Those that one that is there takes the place of, with that one. */
	Map<Candidate, Candidate> replaced() {
		return replaced;
	}

	private boolean isTooMuch() {
		return ++comparisons > MAX_COMPARISONS;
	}

	private List<Candidate> and(List<Candidate> others) {
		List<Candidate> all = new ArrayList<>(loaded);
		all.addAll(others);
		return all;
	}

	private List<Candidate> left() {
		return out.stream().filter(candidate -> !reasons.containsKey(candidate) && !replaced.containsKey(candidate)).toList();
	}

	private Candidate copy(Candidate candidate) {
		String id = candidate.file().first().id();
		Candidate owner = owners.get(id);
		return owner != null && owner.file().first().id().equals(id) ? owner : null;
	}

	private void given(Candidate candidate, String reason) {
		if (reason != null) give(candidate, reason);
	}

	private void give(Candidate candidate, String reason) {
		reasons.put(candidate, reason);
		gone(candidate, reason);
	}

	private void replace(Candidate candidate, Candidate used) {
		replaced.put(candidate, used);
		gone(candidate, Survivors.instead(candidate, used));
	}

	private void gone(Candidate candidate, String cause) {
		causes.put(candidate, Survivors.bounded(cause));
		open.add(candidate);
	}

	/** Those that need one that has a reason not to be there. */
	private void follow() {
		while (!open.isEmpty()) {
			Candidate gone = open.remove();
			String cause = causes.get(gone);
			for (Mod mod : gone.file().mods()) {
				for (Need need : missed.getOrDefault(mod.id(), List.of())) {
					if (isTooMuch()) return;
					if (reasons.containsKey(need.candidate()) || replaced.containsKey(need.candidate())) continue;
					// An older copy is often left there as well, but isn't the one that is missed.
					if (!Rules.isIn(environment.rules(), need.dependency(), mod.version())) continue;
					reasons.put(need.candidate(), Rules.disabled(names, need.mod(), mod.id(), cause));
					gone(need.candidate(), cause);
				}
			}
		}
	}

	/** What is wrong with a jar beside those that are there, but for what else isn't, which it may need. */
	private String beside(Candidate candidate, Candidate copy) {
		Map<String, String> own = new HashMap<>();
		for (Mod mod : candidate.file().mods()) own.put(mod.id(), mod.version());
		Rules.Mods mods = (id, range) -> {
			String version = own.get(id);
			if (version == null) {
				Survivors.Present other = environment.find(id, range);
				if (other != null) return other;
				Candidate owner = owners.get(id);
				if (owner == null || owner == copy) return null;
				version = owner.file().mods().stream().filter(mod -> mod.id().equals(id)).findFirst().orElseThrow().version();
			}
			return new Survivors.Present(version, version);
		};
		for (Mod mod : candidate.file().mods()) {
			Candidate owner = owners.get(mod.id());
			if (owner != null && owner != copy) return Resolver.shared(names, mod, owner);
		}
		for (Type type : List.of(Type.REQUIRED, Type.OPTIONAL, Type.INCOMPATIBLE)) {
			for (Mod mod : candidate.file().mods()) {
				for (Dependency dependency : mod.dependencies()) {
					if (dependency.type() != type || !counts(dependency)) continue;
					if (type == Type.REQUIRED && mods.find(dependency.id(), dependency.range()) == null) {
						if (copy != null && owners.get(dependency.id()) == copy) return Resolver.shared(names, candidate.file().first(), copy);
						if (isInFolder(dependency)) {
							missed.computeIfAbsent(dependency.id(), id -> new ArrayList<>()).add(new Need(candidate, mod, dependency));
							continue;
						}
					}
					String problem = Rules.problem(environment.rules(), mods, names, mod, dependency);
					if (problem != null) return problem;
				}
			}
			for (Mod mod : candidate.file().mods()) {
				for (Need need : asked.getOrDefault(mod.id(), List.of())) {
					if (isTooMuch()) return null;
					if (need.dependency().type() != type || need.candidate() == copy) continue;
					String problem = Rules.problem(environment.rules(), mods, names, need.mod(), need.dependency());
					if (problem != null) return problem;
				}
			}
		}
		// In its place it would take more away than it brings.
		return copy == null || Resolver.ids(candidate).containsAll(Resolver.ids(copy)) ? null : Resolver.shared(names, candidate.file().first(), copy);
	}

	/** What a mod is told whose own jar's isn't there, if nothing else is wrong. For those that need it that is no reason. */
	private String leftover(Candidate candidate) {
		Candidate parent = candidate.parent();
		if (parent == null || owners.containsKey(parent.file().first().id())) return null;
		// One that is there may need it, and have another copy of it.
		for (Mod mod : candidate.file().mods()) {
			Candidate used = required.contains(mod.id()) ? owners.get(mod.id()) : null;
			if (used != null) return "the mod of " + parent.source() + ", which brings it, isn't loaded, and " + used.source() + " is used instead";
		}
		return Resolver.broughtBy(parent);
	}

	/** Whether one of the jars that aren't there has what this asks for, or may have it. */
	private boolean isInFolder(Dependency dependency) {
		for (Candidate candidate : providers.getOrDefault(dependency.id(), List.of())) {
			for (Mod mod : candidate.file().mods()) {
				if (isTooMuch()) return true;
				if (mod.id().equals(dependency.id()) && Rules.isIn(environment.rules(), dependency, mod.version())) return true;
			}
		}
		return false;
	}

	private String circle(Candidate candidate) {
		List<Candidate> with = new ArrayList<>(loaded);
		with.remove(copy(candidate));
		with.add(candidate);
		return LoadOrder.cycles(with, environment, names).values().stream().findFirst().orElse(null);
	}

	/** For those that only lack one another, or what one that is there says about that. */
	private void together(List<Candidate> left, Map<Candidate, String> unsure) {
		if (left.isEmpty()) return;
		List<Candidate> all = and(left);
		Resolution beside = Resolver.resolve(all, reasons, with.apply(all), releases);
		Map<Candidate, String> rejected = new HashMap<>();
		beside.disabled().forEach(one -> rejected.put(one.candidate(), one.reason()));
		String hurt = loaded.stream().filter(rejected::containsKey).findFirst()
				.map(one -> "beside it " + one.file().first().id() + " can't be loaded: " + rejected.get(one)).orElse("it doesn't work together with those that are loaded");
		Map<String, List<Candidate>> broken = new HashMap<>();
		for (Candidate candidate : out) {
			if (reasons.containsKey(candidate)) broken.computeIfAbsent(candidate.jar(), jar -> new ArrayList<>()).add(candidate);
		}
		for (Candidate candidate : left) {
			String leftover = leftover(candidate);
			if (leftover != null) {
				reasons.put(candidate, leftover);
				continue;
			}
			List<Candidate> others = broken.get(candidate.jar());
			String reason = unsure.get(candidate);
			// It may have lacked what is there now, and be out for the others.
			if (reason != null && others != null) reason += "; " + alsoHolding(others);
			if (reason == null) reason = rejected.get(candidate);
			if (reason == null && others != null) reason = alsoHolding(others);
			given(candidate, reason);
		}
		follow();
		for (Candidate candidate : left) reasons.putIfAbsent(candidate, hurt);
	}

	/** Which of several it can't do without isn't known. */
	private String alsoHolding(List<Candidate> broken) {
		if (broken.size() == 1) return Resolver.alsoHolding(broken.get(0), reasons.get(broken.get(0)));
		String named = broken.stream().limit(MAX_NAMED).map(Candidate::source).collect(Collectors.joining(", "));
		return "its jar also holds mods that can't be loaded: " + named + (broken.size() > MAX_NAMED ? " and " + (broken.size() - MAX_NAMED) + " more" : "");
	}

	/** What the mods that are there advise against, and those that are there more than once. */
	Set<String> warnings() {
		Set<String> warnings = new TreeSet<>(Rules.discouraged(new Survivors(loaded, environment, names, Map.of(), Map.of())));
		warnings.addAll(Resolver.twice(replaced, names, releases));
		return warnings;
	}
}
