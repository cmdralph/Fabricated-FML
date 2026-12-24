package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.enums.EnumClashes;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Needs;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.resolve.Releases;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;

/**
 * Finds the mods that work together. First it drops what can't work, and what needs it, until all that is left can. A mod
 * may only have been out because of one that is out now too, so at the end each jar that isn't there is tried beside those
 * that are, whatever the reason was, and stays where that works.
 */
public final class Settling {
	/**
	 * In how many rounds mods of one jar may turn out broken; after that the next takes the whole jar with it. A jar may
	 * bundle a thousand mods of which each breaks the next, and each round looks at all mods again.
	 */
	static final int PATIENCE = 3;
	/** How often some of the copies that can't be loaded are dropped before the others. */
	private static final int MAX_STEPS = 16;
	private static final int MAX_NAMED = 3;
	private static final int MAX_ENVIRONMENTS = 8;

	private final Discovery discovery;
	private final Platform platform;
	private final Environment environment;
	private final Map<String, String> taken;
	private final Collection<String> ours;
	private final EnumTable enums;
	private final EnumClashes clashes;
	/** The enums that mods add to and the game hasn't, so only a mod or a library can. */
	private final Set<String> enumsOfMods = new HashSet<>();
	/** Which of those each jar that was looked into has. */
	private final Map<Path, Set<String>> enumsOfJars = new HashMap<>();
	private final Map<Candidate, ModJar> mods = new LinkedHashMap<>();
	/** Those that aren't tried, with the reason. */
	private final Map<Candidate, String> unusable = new LinkedHashMap<>();
	/** What was found wrong with the others, but for what the rules about their descriptions say. */
	private final Map<Candidate, String> faults = new LinkedHashMap<>();
	/** Of those, and of any other that was looked at, what is wrong with it by itself. */
	private final Map<Candidate, Own> own = new LinkedHashMap<>();
	/** Those that ever took too much, which may have been due to others. */
	private final Set<Candidate> exhausted = new HashSet<>();
	/** Found at fault before all had to begin again: what is there without them is found first. */
	private final Set<Candidate> suspects = new HashSet<>();
	/** Of all jars, so that what is better stays so whichever of them are looked at: each step leads to something better. */
	private final Releases releases;
	/** Those on whose copy of a library it depends which mod languages are there. */
	private final Set<Candidate> offering;
	/** What there was beside the last few choices of those. It is asked for each mod that isn't loaded, mostly for the same. */
	private final Map<Set<Candidate>, Environment> environments = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Set<Candidate>, Environment> eldest) {
			return size() > MAX_ENVIRONMENTS;
		}
	};
	private Translation translation;

	/** @param beside the mods it was seen beside */
	private record Own(Set<Candidate> beside, String reason) {
	}

	/** @param ids of all mods that will be there */
	public record Outcome(Resolution resolution, List<Translated> mods, List<Library> libraries, Set<String> ids) {
		private List<Candidate> loaded() {
			return resolution.loaded();
		}
	}

	/** Translates and checks the mods together. */
	public interface Translation {
		/** @param checked those of the mods whose results are needed: all, or a few to see whether the others are worth the work */
		List<Translated> translate(List<ModJar> mods, List<ModJar> checked, List<Library> libraries, Set<String> ids)
				throws IOException, JsonException, ReflectiveOperationException;
	}

	/**
	 * @param environment what is there, but for the mod languages, which depend on the mods
	 * @param taken the names of mixin configs that are used already, with whose they are
	 * @param ours  those of the platform's runtime and seams, needed or not
	 * @param enums the game's enums that mods may add constants to
	 */
	public Settling(Discovery discovery, Platform platform, Environment environment, Map<String, String> taken, Collection<String> ours,
			EnumTable enums) {
		this.discovery = discovery;
		this.platform = platform;
		this.environment = environment;
		this.taken = taken;
		this.ours = ours;
		this.enums = enums;
		this.clashes = new EnumClashes(enums);
		this.releases = Releases.of(discovery.mods().stream().map(ModJar::candidate).toList());
		this.offering = discovery.offering();
	}

	/** Ends the settling, which has to begin again without these. */
	private static final class Changed extends RuntimeException {
		private final transient List<Translated> lost;

		private Changed(List<Translated> lost) {
			super(null, null, false, false);
			this.lost = lost;
		}
	}

	/** @param off the ids of mods the player turned off */
	public Outcome settle(Collection<String> off, Translation translation) throws IOException, JsonException, ReflectiveOperationException {
		this.translation = translation;
		unusable.putAll(discovery.unsupported());
		for (ModJar mod : discovery.mods()) {
			if (mod.file().mods().stream().anyMatch(one -> off.contains(one.id()))) unusable.put(mod.candidate(), "turned off in config/" + Config.FILE_NAME);
			else if (!unusable.containsKey(mod.candidate())) mods.put(mod.candidate(), mod);
		}
		for (Candidate candidate : mods.keySet()) {
			for (EnumEntry entry : discovery.enumEntries(candidate)) {
				if (!enums.enums().containsKey(entry.target())) enumsOfMods.add(entry.target());
			}
		}
		while (true) {
			try {
				return settle();
			} catch (Changed changed) {
				leaveOut(changed.lost);
				// Those that ran out go together again: one after the other each would take all the time it may.
				suspects.addAll(faults.keySet());
				suspects.removeAll(exhausted);
				faults.clear();
			}
		}
	}

	/** With all else their jars hold. */
	private void leaveOut(List<Translated> lost) {
		lost.forEach(one -> unusable.put(one.mod().candidate(), reason(one)));
		for (Translated one : lost) {
			Candidate broken = one.mod().candidate();
			for (Candidate candidate : mods.keySet()) {
				if (candidate.jar().equals(broken.jar())) unusable.putIfAbsent(candidate, Resolver.alsoHolding(broken, reason(one)));
			}
		}
		mods.keySet().removeAll(unusable.keySet());
	}

	private Outcome settle() throws IOException, JsonException, ReflectiveOperationException {
		List<Candidate> first = mods.keySet().stream().filter(candidate -> !suspects.contains(candidate)).toList();
		Outcome best = withOthers(attempt(null, first, true, faults).orElseThrow());
		if (first.size() < mods.size()) {
			// Those that only work together have not been there together.
			Outcome more = attempt(best, mods.keySet(), true, new HashMap<>()).orElse(null);
			if (more != null) best = withOthers(more);
		}
		// What was dropped on the way may have decided who had to go for whom.
		List<Candidate> innocent = mods.keySet().stream().filter(candidate -> !faults.containsKey(candidate)).toList();
		List<Candidate> expected = resolve(new LinkedHashSet<>(innocent), Set.of(), new HashMap<>()).loaded();
		if (!Set.copyOf(expected).equals(Set.copyOf(best.loaded())) && !releases.isBetter(best.loaded(), expected)) {
			best = withOthers(attempt(null, innocent, true, faults).orElseThrow());
		}
		// Before the jars are compared with what was found: it may take another look.
		Map<Candidate, String> told = ownReasons(best);
		// The last look may have been at others.
		List<Translated> replaced = best.loaded().stream().map(mods::get).filter(mod -> !discovery.isAsFound(mod)).map(Translated::replaced).toList();
		if (!replaced.isEmpty()) throw new Changed(replaced);
		Set<Candidate> others = new LinkedHashSet<>(unusable.keySet());
		out(best).forEach(others::addAll);
		Map<Candidate, String> refused = new HashMap<>();
		discovery.refused().forEach(jar -> jar.known().forEach(candidate -> refused.put(candidate, jar.reason())));
		faults.putAll(told);
		return new Outcome(Resolver.explained(best.loaded(), others, refused, unusable, faults, this::beside, releases), best.mods(), best.libraries(),
				best.ids());
	}

	/**
	 * What was found wrong with a mod by itself may be untrue beside a mod that wasn't there then, as where that one has the
	 * class that was missing. Such a one is looked at again beside those that are, and told only what holds there.
	 */
	private Map<Candidate, String> ownReasons(Outcome best) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, String> reasons = new HashMap<>();
		Map<String, Set<Candidate>> again = new LinkedHashMap<>();
		for (Map.Entry<Candidate, Own> one : own.entrySet()) {
			Candidate candidate = one.getKey();
			if (!mods.containsKey(candidate) || best.loaded().contains(candidate)) continue;
			if (one.getValue().beside().containsAll(best.loaded())) reasons.put(candidate, one.getValue().reason());
			else again.computeIfAbsent(candidate.jar(), jar -> new LinkedHashSet<>()).add(candidate);
		}
		for (Set<Candidate> broken : again.values()) {
			// Where what it needs can't be there beside those that are, that is the reason.
			broken.removeIf(one -> !resolveAlone(Set.of(one), best).loaded().contains(one));
			// Each look may take all the time that a jar is given. Of those it doesn't come to, nothing is said of what is wrong with them.
			for (int looks = 0; looks < PATIENCE && !broken.isEmpty(); looks++) broken.removeAll(lookAgain(broken, best, reasons));
		}
		return reasons;
	}

	/** Those that are there, but for the copies that one of these mods would take the place of. */
	private static Set<Candidate> staying(Set<Candidate> broken, Outcome best) {
		Set<String> taken = broken.stream().flatMap(one -> one.file().mods().stream()).map(mod -> mod.id()).collect(Collectors.toSet());
		// One with a mod that none of them has stays: the class that is missing may be that one's.
		return best.loaded().stream().filter(there -> !there.file().mods().stream().allMatch(mod -> taken.contains(mod.id())))
				.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** With what they need only: what others say of these mods isn't asked here, only which copies they can be with. */
	private Resolution resolveAlone(Set<Candidate> broken, Outcome best) {
		Set<Candidate> staying = staying(broken, best);
		Map<String, List<Candidate>> offered = byId(mods.keySet());
		offered.putAll(byId(staying));
		Set<Candidate> needed = withWhatTheyNeed(broken, new HashSet<>(), offered);
		staying.stream().filter(offering::contains).forEach(needed::add);
		return resolveBeside(needed);
	}

	/**
	 * Finds what is wrong with mods of one jar by themselves where they would load: beside those that are there, but for copies
	 * that they would take the place of, with what they bundle and what they need. Changes nothing about which mods load.
	 *
	 * @param broken  each of which can be there with what it needs
	 * @param reasons gets those of the mods with which something is wrong
	 * @return those that were looked at, one at least
	 */
	private Set<Candidate> lookAgain(Set<Candidate> broken, Outcome best, Map<Candidate, String> reasons)
			throws IOException, JsonException, ReflectiveOperationException {
		Set<String> there = byId(best.loaded()).keySet();
		// One that takes the place of another is looked at alone: the rest of them would be there beside that other one.
		Set<Candidate> looked = broken.stream().filter(one -> one.file().mods().stream().noneMatch(mod -> there.contains(mod.id())))
				.collect(Collectors.toCollection(LinkedHashSet::new));
		Resolution together = resolveAlone(looked, best);
		looked.retainAll(together.loaded());
		if (looked.isEmpty()) {
			looked.add(broken.iterator().next());
			together = resolveAlone(looked, best);
		}
		Set<Candidate> some = staying(looked, best);
		some.addAll(together.loaded());
		Set<String> ids = ids(best.resolution());
		some.forEach(one -> one.file().mods().forEach(mod -> ids.add(mod.id())));
		for (Candidate part : mods.keySet()) {
			boolean isBundled = Stream.iterate(part.parent(), Objects::nonNull, Candidate::parent).anyMatch(looked::contains);
			if (isBundled && part.file().mods().stream().noneMatch(mod -> ids.contains(mod.id()))) some.add(part);
		}
		some.forEach(one -> one.file().mods().forEach(mod -> ids.add(mod.id())));
		// Which of the libraries can't be there together is for the resolution to say.
		List<Library> libraries = discovery.libraries(List.copyOf(some), new HashMap<>());
		for (Translated one : translation.translate(some.stream().map(mods::get).toList(), looked.stream().map(mods::get).toList(), libraries, ids)) {
			if (looked.contains(one.mod().candidate()) && !one.lost() && !one.ranOut() && one.copied().isEmpty() && !one.verdict().broken().isEmpty()) {
				reasons.put(one.mod().candidate(), reason(one));
			}
		}
		return looked;
	}

	/** What is there besides these mods: with the mod languages that they bring, or that are there whatever loads. */
	private Environment beside(Collection<Candidate> mods) {
		return environments.computeIfAbsent(mods.stream().filter(offering::contains).collect(Collectors.toSet()),
				deciding -> {
					Discovery.Loaders loaders = discovery.loaders(deciding);
					return environment.withLoaders(loaders.versions(), loaders.missing());
				});
	}

	/**
	 * Resolves these beside the mod languages of those that load: one that doesn't has no say in which there are. Each such
	 * is left aside, first those that can't be loaded, as others may then take their place.
	 */
	private Resolution resolveBeside(Set<Candidate> some) {
		Set<Candidate> there = new LinkedHashSet<>(some);
		while (true) {
			Resolution resolution = Resolver.resolve(List.copyOf(there), Map.of(), beside(there), releases);
			Set<Candidate> out = resolution.disabled().stream().map(Rejection::candidate).filter(offering::contains).collect(Collectors.toSet());
			if (out.isEmpty()) out = resolution.replaced().keySet().stream().filter(offering::contains).collect(Collectors.toSet());
			if (!there.removeAll(out)) return resolution;
		}
	}

	/**
	 * Tries each jar that isn't there beside what is, until none of them fits any more. First only the new mods are looked
	 * at, each time beside all that fitted before; whether the others still work then is seen once, for all of them.
	 */
	private Outcome withOthers(Outcome start) throws IOException, JsonException, ReflectiveOperationException {
		Outcome best = start;
		Map<Set<Candidate>, Outcome> harmful = new HashMap<>();
		while (true) {
			Outcome most = best;
			List<Set<Candidate>> fitting = new ArrayList<>();
			for (Set<Candidate> jar : out(best)) {
				if (harmful.get(jar) == best) continue;
				Outcome more = with(most, jar, false).orElse(null);
				if (more == null) continue;
				most = more;
				fitting.add(jar);
			}
			if (fitting.isEmpty()) return best;
			Outcome more = attempt(best, most.loaded(), true, new HashMap<>()).orElse(null);
			best = more == null ? add(best, fitting, harmful) : more;
		}
	}

	/** Adds those of the jars that don't harm what is there; all together do. */
	private Outcome add(Outcome best, List<Set<Candidate>> jars, Map<Set<Candidate>, Outcome> harmful)
			throws IOException, JsonException, ReflectiveOperationException {
		Outcome most = best;
		for (Set<Candidate> jar : jars) {
			Outcome more = with(most, jar, true).orElse(null);
			if (more == null) harmful.put(jar, most);
			else most = more;
		}
		return most;
	}

	/** Tries the mods of a jar beside what is there, with what they need, and notes what is wrong with them. */
	private Optional<Outcome> with(Outcome kept, Set<Candidate> jar, boolean all) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, String> found = new HashMap<>();
		Optional<Outcome> outcome = attempt(kept, withWhatTheyNeed(jar, ids(kept.resolution()), byId(mods.keySet())), all, found);
		faults.keySet().removeAll(jar);
		found.forEach((candidate, reason) -> {
			if (jar.contains(candidate)) faults.put(candidate, reason);
		});
		return outcome;
	}

	/**
	 * Drops what can't work until the rest can.
	 *
	 * @param kept  what has to be there in the end as well; null when nothing has to
	 * @param some  what may be dropped
	 * @param all   whether to look at all mods again, or only at those that aren't in {@code kept}
	 * @param found gets why some of {@code some} were dropped
	 * @return empty when nothing is won over {@code kept}
	 */
	private Optional<Outcome> attempt(Outcome kept, Collection<Candidate> some, boolean all, Map<Candidate, String> found)
			throws IOException, JsonException, ReflectiveOperationException {
		Set<Candidate> before = kept == null ? Set.of() : Set.copyOf(kept.loaded());
		Set<Candidate> left = new LinkedHashSet<>(before);
		left.addAll(some);
		Map<String, Integer> rounds = new HashMap<>();
		while (true) {
			Resolution resolution = resolve(left, before, rounds);
			if (kept != null && !releases.isBetter(resolution.loaded(), kept.loaded())) {
				// A copy that is used instead of another may cost more than it brings.
				Map<Candidate, String> instead = new LinkedHashMap<>();
				resolution.replaced().values().stream().filter(used -> !before.contains(used)).forEach(used -> instead.put(used, ""));
				if (instead.isEmpty()) return Optional.empty();
				addTheirJars(instead, left, rounds);
				left.removeAll(instead.keySet());
				continue;
			}
			List<ModJar> loading = resolution.loaded().stream().map(mods::get).toList();
			List<ModJar> checked = all ? loading : loading.stream().filter(mod -> !before.contains(mod.candidate())).toList();
			Map<Candidate, String> broken = new LinkedHashMap<>();
			Outcome outcome = check(resolution, loading, checked, broken);
			if (broken.isEmpty()) return Optional.of(outcome);
			Candidate hurt = broken.keySet().stream().filter(before::contains).findFirst().orElse(null);
			if (hurt != null) {
				String reason = "beside it " + hurt.file().first().id() + " can't be loaded: " + broken.get(hurt);
				for (Candidate candidate : resolution.loaded()) {
					if (!before.contains(candidate)) found.put(candidate, broken.getOrDefault(candidate, reason));
				}
				return Optional.empty();
			}
			addTheirJars(broken, left, rounds);
			found.putAll(broken);
			left.removeAll(broken.keySet());
		}
	}

	/**
	 * Resolves these, and drops from them what others give way to although it can't be loaded itself. So it does with what jars
	 * bundle whose own mod isn't loaded, if no other needs it: beside the Fabric mods that take the place of the rest of such a jar
	 * it may stop the game, and nobody asked for it. Those stay among the ones that are left: with others there it may be needed.
	 */
	private Resolution resolve(Set<Candidate> left, Set<Candidate> kept, Map<String, Integer> rounds) {
		Set<Candidate> there = new LinkedHashSet<>(left);
		for (int step = 0; ; step++) {
			Resolution resolution = resolveBeside(there);
			Set<Candidate> used = new HashSet<>(resolution.replaced().values());
			Map<Candidate, String> broken = new LinkedHashMap<>();
			for (Rejection rejection : resolution.disabled()) {
				if (used.contains(rejection.candidate()) && !kept.contains(rejection.candidate())) broken.put(rejection.candidate(), rejection.reason());
			}
			if (broken.isEmpty()) {
				// That a mod counts on a language another brings doesn't show in what it requires.
				if (!there.removeIf(Needs.wanted(resolution.loaded(), offering, environment.client()).negate())) return resolution;
				continue;
			}
			// One that is only out because of another of them may do with a copy that takes that one's place.
			Set<Candidate> first = Needs.first(broken.keySet(), environment.client());
			if (first.size() == broken.size() || step >= MAX_STEPS) {
				addTheirJars(broken, left, rounds);
				first = broken.keySet();
			}
			left.removeAll(first);
			there.removeAll(first);
		}
	}

	/** @param broken gets those of the mods that can't be loaded together with the others, with the reason */
	private Outcome check(Resolution resolution, List<ModJar> loading, List<ModJar> checked, Map<Candidate, String> broken)
			throws IOException, JsonException, ReflectiveOperationException {
		Set<String> ids = ids(resolution);
		List<Library> libraries = discovery.libraries(resolution.loaded(), broken);
		broken.putAll(MixinConfigs.unfit(loading, platform, ids, taken, ours));
		List<Translated> result = List.of();
		if (broken.isEmpty()) {
			result = translation.translate(loading, checked, libraries, ids);
			List<Translated> lost = result.stream().filter(Translated::lost).toList();
			if (!lost.isEmpty()) throw new Changed(lost);
			Set<Candidate> beside = Set.copyOf(resolution.loaded());
			for (Translated one : result) {
				if (one.ranOut()) exhausted.add(one.mod().candidate());
				own.remove(one.mod().candidate());
				if (one.verdict().broken().isEmpty()) continue;
				broken.put(one.mod().candidate(), reason(one));
				if (one.copied().isEmpty() && !one.ranOut()) own.put(one.mod().candidate(), new Own(beside, reason(one)));
			}
		}
		if (broken.isEmpty()) broken.putAll(MixinConfigs.clashes(loading, ids));
		if (broken.isEmpty()) leaveOutEnumClashes(loading, libraries);
		return new Outcome(resolution, result, libraries, ids);
	}

	/**
	 * What mods add to one enum may stop the platform, though each of them would be fine alone. What {@link EnumClashes}
	 * names of them, and only that, is left out for good: tried beside the others again, it would bring the clash back.
	 */
	private void leaveOutEnumClashes(List<ModJar> loading, List<Library> libraries) {
		Map<String, List<ModJar>> jars = loading.stream()
				.collect(Collectors.groupingBy(mod -> mod.candidate().jar(), LinkedHashMap::new, Collectors.toList()));
		Map<String, List<EnumEntry>> added = new LinkedHashMap<>();
		jars.forEach((jar, some) -> added.put(jar, some.stream().flatMap(mod -> discovery.enumEntries(mod.candidate()).stream()).toList()));
		if (added.values().stream().allMatch(List::isEmpty)) return;
		Map<String, EnumClashes.Lost> lost = clashes.find(added, enumsOfMods(loading, libraries)::contains, needs(jars));
		if (lost.isEmpty()) return;
		throw new Changed(lost.entrySet().stream().map(one -> {
			ModJar mod = jars.get(one.getKey()).stream()
					.filter(some -> some.candidate().file().mods().stream().anyMatch(its -> its.id().equals(one.getValue().mod())))
					.findFirst().orElseThrow();
			return Translated.clashing(mod, one.getValue().reason());
		}).toList());
	}

	/** Those of {@link #enumsOfMods} that one of the jars has. */
	private Set<String> enumsOfMods(List<ModJar> loading, List<Library> libraries) {
		Set<String> there = new HashSet<>();
		if (enumsOfMods.isEmpty()) return there;
		Stream.concat(loading.stream().map(ModJar::path), libraries.stream().map(Library::path))
				.forEach(jar -> there.addAll(enumsOfJars.computeIfAbsent(jar, one -> Discovery.classesAmong(one, enumsOfMods))));
		return there;
	}

	/** The other jars that one can't be there without: those that alone bring what a mod of it requires. */
	private Function<String, List<String>> needs(Map<String, List<ModJar>> jars) {
		Map<String, String> brought = new HashMap<>();
		jars.forEach((jar, some) -> some.forEach(mod -> mod.candidate().file().mods().forEach(its -> brought.put(its.id(), jar))));
		return jar -> jars.get(jar).stream().flatMap(mod -> Needs.of(mod.candidate(), environment.client())).map(brought::get)
				.filter(other -> other != null && !other.equals(jar)).toList();
	}

	private static String reason(Translated one) {
		String problems = Verdict.shorten(one.verdict().broken());
		if (one.copied().isEmpty()) return problems;
		String others = one.copied().stream().map(Candidate::source).sorted().limit(MAX_NAMED).collect(Collectors.joining(", "));
		if (one.copied().size() > MAX_NAMED) others += " and others";
		return "other copies of some of its classes are used, from " + others + ": " + problems;
	}

	/** Adds the other mods of a jar whose mods are at fault again and again. */
	private static void addTheirJars(Map<Candidate, String> broken, Set<Candidate> left, Map<String, Integer> rounds) {
		Map<String, String> jars = new HashMap<>();
		broken.forEach((candidate, reason) -> jars.putIfAbsent(candidate.jar(), Resolver.alsoHolding(candidate, reason)));
		jars.keySet().removeIf(jar -> rounds.merge(jar, 1, Integer::sum) <= PATIENCE);
		for (Candidate candidate : left) {
			String reason = jars.get(candidate.jar());
			if (reason != null) broken.putIfAbsent(candidate, reason);
		}
	}

	/** The mods that aren't there, by the jar in the mods folder that brings them. */
	private Collection<Set<Candidate>> out(Outcome outcome) {
		Set<Candidate> loaded = Set.copyOf(outcome.loaded());
		Map<String, Set<Candidate>> out = new TreeMap<>();
		for (Candidate candidate : mods.keySet()) {
			if (!loaded.contains(candidate)) out.computeIfAbsent(candidate.jar(), jar -> new LinkedHashSet<>()).add(candidate);
		}
		return out.values();
	}

	/**
	 * These and all that they require, as far as it is offered.
	 *
	 * @param there the ids that nothing is asked for; gets those of all these
	 */
	private Set<Candidate> withWhatTheyNeed(Set<Candidate> some, Set<String> there, Map<String, List<Candidate>> offered) {
		some.forEach(candidate -> candidate.file().mods().forEach(mod -> there.add(mod.id())));
		Set<Candidate> all = new LinkedHashSet<>(some);
		Deque<Candidate> open = new ArrayDeque<>(some);
		while (!open.isEmpty()) {
			for (String id : Needs.of(open.remove(), environment.client()).filter(there::add).toList()) {
				for (Candidate needed : offered.getOrDefault(id, List.of())) {
					if (all.add(needed)) open.add(needed);
				}
			}
		}
		return all;
	}

	private static Map<String, List<Candidate>> byId(Collection<Candidate> some) {
		Map<String, List<Candidate>> byId = new HashMap<>();
		for (Candidate candidate : some) {
			candidate.file().mods().forEach(mod -> byId.computeIfAbsent(mod.id(), id -> new ArrayList<>()).add(candidate));
		}
		return byId;
	}

	private Set<String> ids(Resolution resolution) {
		Set<String> ids = new HashSet<>(environment.fabric().keySet());
		ids.addAll(environment.provided().keySet());
		for (Candidate candidate : resolution.loaded()) candidate.file().mods().forEach(mod -> ids.add(mod.id()));
		return ids;
	}
}
