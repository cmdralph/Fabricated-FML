package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Fault;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;

/**
 * Drops what can't work, and what needs it, until all that is left can. No mod is left out on account of another jar's
 * that isn't there in the end: such a mod gets another try, and all is decided again without the one that was to blame.
 */
public final class Settling {
	/**
	 * In how many rounds mods of one jar may turn out broken; after that the next takes the whole jar with it. A jar may
	 * bundle a thousand mods of which each breaks the next, and each round looks at all mods again.
	 */
	static final int PATIENCE = 3;
	/** The same for mods that others are left out for although they can't be loaded themselves. */
	private static final int RESTARTS = 1;
	/** How often one jar's mods may try again without another's: more often than those can be found at fault, and not for ever. */
	private static final int RETURNS = PATIENCE + RESTARTS + 2;
	private static final int MAX_NAMED = 3;

	private final Discovery discovery;
	private final Platform platform;
	private final Environment environment;
	private final Map<String, String> taken;
	private final Collection<String> ours;

	/** @param ids of all mods that will be there */
	public record Outcome(Resolution resolution, List<Translated> mods, List<Library> libraries, Set<String> ids) {
	}

	/** Translates and checks the mods together. */
	public interface Translation {
		List<Translated> translate(List<ModJar> mods, List<Library> libraries, Set<String> ids)
				throws IOException, JsonException, ReflectiveOperationException;
	}

	/**
	 * @param taken the names of mixin configs that are used already, with whose they are
	 * @param ours  those of the platform's runtime and seams
	 */
	public Settling(Discovery discovery, Platform platform, Environment environment, Map<String, String> taken, Collection<String> ours) {
		this.discovery = discovery;
		this.platform = platform;
		this.environment = environment;
		this.taken = taken;
		this.ours = ours;
	}

	/** @param off the ids of mods the player turned off */
	public Outcome settle(Collection<String> off, Translation translation) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, Fault> unusable = new LinkedHashMap<>();
		discovery.unsupported().forEach((candidate, reason) -> unusable.put(candidate, new Fault(reason)));
		for (ModJar mod : discovery.mods()) {
			if (mod.file().mods().stream().anyMatch(one -> off.contains(one.id()))) {
				unusable.put(mod.candidate(), new Fault("turned off in config/" + Config.FILE_NAME));
			}
		}
		Map<String, Tally> restarts = new HashMap<>();
		Map<String, Tally> rounds = new HashMap<>();
		Map<List<String>, Integer> returns = new HashMap<>();
		Resolution resolution = resolve(unusable);
		while (true) {
			Map<Candidate, Fault> needless = needless(resolution, unusable.keySet());
			if (!needless.isEmpty()) {
				addTheirJars(needless, usable(unusable), restarts, RESTARTS);
				unusable.putAll(needless);
				resolution = resolve(unusable);
				continue;
			}
			Outcome outcome = settle(resolution, unusable, rounds, translation);
			giveBack(unusable, outcome.resolution(), returns);
			resolution = resolve(unusable);
			if (Set.copyOf(resolution.loaded()).equals(Set.copyOf(outcome.resolution().loaded()))) return outcome;
		}
	}

	private List<ModJar> usable(Map<Candidate, Fault> unusable) {
		return discovery.mods().stream().filter(mod -> !unusable.containsKey(mod.candidate())).toList();
	}

	private Resolution resolve(Map<Candidate, Fault> unusable) {
		return Resolver.resolve(usable(unusable).stream().map(ModJar::candidate).toList(), unusable, environment);
	}

	/** @param unusable gets those found at fault */
	private Outcome settle(Resolution resolved, Map<Candidate, Fault> unusable, Map<String, Tally> rounds, Translation translation)
			throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, ModJar> mods = new HashMap<>();
		for (ModJar mod : discovery.mods()) mods.put(mod.candidate(), mod);
		Resolution resolution = resolved;
		while (true) {
			Map<Candidate, String> unfit = new LinkedHashMap<>();
			Set<String> ids = ids(resolution);
			List<ModJar> loading = resolution.loaded().stream().map(mods::get).toList();
			List<Library> libraries = discovery.libraries(resolution.loaded(), unfit);
			unfit.putAll(MixinConfigs.unfit(loading, platform, ids, taken, ours));
			Map<Candidate, Fault> faults = new LinkedHashMap<>();
			unfit.forEach((candidate, reason) -> faults.put(candidate, new Fault(reason)));
			List<Translated> result = List.of();
			if (faults.isEmpty()) {
				result = translation.translate(loading, libraries, ids);
				for (Translated one : result) {
					if (!one.verdict().broken().isEmpty()) faults.put(one.mod().candidate(), fault(one));
				}
			}
			if (faults.isEmpty()) faults.putAll(MixinConfigs.clashes(loading, ids));
			if (faults.isEmpty()) return new Outcome(resolution, result, libraries, ids);
			Substitutes substitutes = new Substitutes(resolution, ids, discovery.replacedLibraries(resolution.loaded(), libraries));
			faults.replaceAll((candidate, fault) -> fault.and(substitutes.of(candidate)));
			addTheirJars(faults, loading, rounds, PATIENCE);
			unusable.putAll(faults);
			resolution = Resolver.without(resolution, faults, environment);
		}
	}

	private static Fault fault(Translated one) {
		String problems = Verdict.shorten(one.verdict().broken());
		if (one.copied().isEmpty()) return new Fault(problems);
		String others = one.copied().stream().map(Candidate::source).sorted().limit(MAX_NAMED).collect(Collectors.joining(", "));
		if (one.copied().size() > MAX_NAMED) others += " and others";
		return new Fault("other copies of some of its classes are used, from " + others + ": " + problems, one.copied());
	}

	/**
	 * The mods others were left out for that aren't there themselves, each with why it isn't. One that is itself out on
	 * account of such a mod may be there without that one, so it stays among the rest.
	 *
	 * @param known those that were found to be so before
	 */
	private static Map<Candidate, Fault> needless(Resolution resolution, Set<Candidate> known) {
		Set<Candidate> loaded = new HashSet<>(resolution.loaded());
		// Those in one circle share one set, of any length.
		Set<Set<Candidate>> causes = Collections.newSetFromMap(new IdentityHashMap<>());
		causes.addAll(resolution.because().values());
		Set<Candidate> blamed = causes.stream().flatMap(Set::stream).filter(one -> !loaded.contains(one) && !known.contains(one)).collect(Collectors.toSet());
		Map<Candidate, Fault> all = new LinkedHashMap<>();
		for (Rejection rejection : resolution.disabled()) {
			Candidate candidate = rejection.candidate();
			if (blamed.contains(candidate)) all.put(candidate, new Fault(rejection.reason(), resolution.because().getOrDefault(candidate, Set.of())));
		}
		Map<Candidate, Fault> needless = new LinkedHashMap<>(all);
		needless.values().removeIf(fault -> !loaded.containsAll(fault.because()));
		if (needless.isEmpty()) all.entrySet().stream().findFirst().ifPresent(first -> needless.put(first.getKey(), first.getValue()));
		return needless;
	}

	/** Lets those try again that are out on account of another jar's mod that isn't there either, and without that one. */
	private static void giveBack(Map<Candidate, Fault> unusable, Resolution resolution, Map<List<String>, Integer> returns) {
		Set<Candidate> loaded = Set.copyOf(resolution.loaded());
		Set<Candidate> causes = new HashSet<>();
		Map<List<String>, Boolean> mayReturn = new HashMap<>();
		unusable.entrySet().removeIf(entry -> {
			if (causes.contains(entry.getKey())) return false;
			String jar = entry.getKey().jar();
			List<Candidate> gone = entry.getValue().because().stream().filter(other -> !loaded.contains(other) && !other.jar().equals(jar))
					.filter(other -> mayReturn.computeIfAbsent(List.of(jar, other.jar()), pair -> returns.merge(pair, 1, Integer::sum) <= RETURNS)).toList();
			causes.addAll(gone);
			return !gone.isEmpty();
		});
		for (Rejection rejection : resolution.disabled()) {
			Candidate candidate = rejection.candidate();
			if (!causes.contains(candidate) || unusable.containsKey(candidate)) continue;
			Set<Candidate> others = new HashSet<>(resolution.because().getOrDefault(candidate, Set.of()));
			others.remove(candidate);
			unusable.put(candidate, new Fault(rejection.reason(), others));
		}
	}

	/** Adds the other mods of a jar whose mods are at fault again and again, on account of whatever other jars' mods were to blame so far. */
	private static void addTheirJars(Map<Candidate, Fault> faults, Collection<ModJar> mods, Map<String, Tally> tallies, int patience) {
		Map<String, Fault> jars = new LinkedHashMap<>();
		for (ModJar mod : mods) {
			Fault fault = faults.get(mod.candidate());
			if (fault == null) continue;
			String jar = mod.candidate().jar();
			jars.putIfAbsent(jar, new Fault("its jar also holds " + mod.file().first().id() + ", which can't be loaded: " + fault.reason()));
			tallies.computeIfAbsent(jar, key -> new Tally()).others.addAll(fault.because());
		}
		jars.replaceAll((jar, fault) -> {
			Tally tally = tallies.get(jar);
			return ++tally.times <= patience ? null : fault.and(tally.others);
		});
		for (ModJar mod : mods) {
			Fault fault = jars.get(mod.candidate().jar());
			if (fault != null) faults.putIfAbsent(mod.candidate(), fault);
		}
	}

	/** How often mods of a jar were at fault, and all those this was on account of. */
	private static final class Tally {
		private int times;
		private final Set<Candidate> others = new HashSet<>();
	}

	private Set<String> ids(Resolution resolution) {
		Set<String> ids = new HashSet<>(environment.fabric().keySet());
		ids.addAll(environment.provided().keySet());
		for (Candidate candidate : resolution.loaded()) candidate.file().mods().forEach(mod -> ids.add(mod.id()));
		return ids;
	}
}
