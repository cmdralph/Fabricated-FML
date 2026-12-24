package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;

/**
 * Decides which jars load and in which order, by FML's rules. Where FML would stop the game, only the jars at fault and
 * those that need them are left out. A jar is one unit, whatever number of mods it has.
 */
public final class Resolver {
	/** Longer versions and ranges are refused: comparing them recurses, and describing a range backtracks. */
	private static final int MAX_VERSION_LENGTH = 256;
	private static final String TOO_LONG = "its mods.toml has a version or version range that is too long";
	/** What Fabric Loader has under ids of its own. */
	private static final Set<String> RESERVED = Set.of("java", "fabricloader");
	/** Our own mod on Fabric; what we add beside it begins with this and a dash. */
	private static final String OURS = "fabricated-fml";
	private static final Comparator<Candidate> BY_ID = Comparator.<Candidate, String>comparing(c -> c.file().first().id())
			.thenComparing(Candidate::source)
			.thenComparing(c -> c.file().toString());

	private Resolver() {
	}

	/**
	 * @param unusable jars that are there but won't load, with the reason; those among the candidates are tried all the same
	 * @param releases of all candidates there are, of which these may be a part
	 */
	public static Resolution resolve(List<Candidate> candidates, Map<Candidate, String> unusable, Environment environment, Releases releases) {
		Map<Candidate, String> excluded = new LinkedHashMap<>();
		unusable.keySet().stream().sorted(BY_ID).forEach(candidate -> excluded.put(candidate, unusable.get(candidate)));
		excluded.keySet().removeAll(new HashSet<>(candidates));
		List<Candidate> usable = new ArrayList<>();
		for (Candidate candidate : candidates.stream().sorted(BY_ID).toList()) {
			if (tooLong(candidate.file())) excluded.put(candidate, TOO_LONG);
			else usable.add(candidate);
		}
		Names names = Names.of(Stream.concat(candidates.stream(), unusable.keySet().stream()).sorted(BY_ID).toList());
		usable.removeIf(candidate -> {
			String reason = replaced(candidate, environment, names);
			if (reason != null) excluded.put(candidate, reason);
			return reason != null;
		});
		Map<Candidate, Candidate> replaced = new LinkedHashMap<>();
		List<Candidate> unique = withoutSharedIds(newest(usable, replaced, releases), names, excluded);
		unique.removeIf(candidate -> {
			String reason = languageProblem(candidate.file(), environment, names);
			if (reason != null) excluded.put(candidate, reason);
			return reason != null;
		});

		Survivors survivors = new Survivors(unique, environment, names, excluded, replaced);
		survivors.remove(Map.of());
		survivors.remove(Rules.broken(survivors, Type.REQUIRED));
		survivors.remove(Rules.broken(survivors, Type.OPTIONAL));
		survivors.remove(Rules.broken(survivors, Type.INCOMPATIBLE));
		survivors.remove(LoadOrder.cycles(survivors.alive(), environment, names));
		Set<String> warnings = new TreeSet<>(Rules.discouraged(survivors));
		warnings.addAll(twice(replaced, names, releases));
		List<Candidate> loaded = LoadOrder.sort(survivors.alive(), environment, replaced.keySet());
		return new Resolution(loaded, sorted(survivors.rejected()), replaced, List.copyOf(warnings));
	}

	/**
	 * A file in the platform's list of those whose mods it lists.
	 *
	 * @param id   the first mod's
	 * @param mods none for the game
	 * @param jar  null for what is no candidate: the game, the platform and what Fabric Loader loads
	 */
	public record Place(String id, List<Mod> mods, Candidate jar) {
		List<String> ids() {
			return mods.isEmpty() ? List.of(id) : mods.stream().map(Mod::id).toList();
		}
	}

	/**
	 * The jars as FML has found them before it sorts them by what their mods ask for. Its sorter keeps this order wherever no
	 * mod asks for another.
	 *
	 * @param loaded   the jars that load
	 * @param replaced those that others took the place of, as {@link Resolution#replaced} has them
	 */
	public static List<Place> found(Collection<Candidate> loaded, Environment environment, Collection<Candidate> replaced) {
		return LoadOrder.found(loaded, environment, replaced);
	}

	/** Those of the jars that load before what has this id and is no candidate, as the platform is, in load order. */
	public static List<Candidate> before(String id, Collection<Candidate> loaded, Environment environment, Collection<Candidate> replaced) {
		return LoadOrder.before(id, loaded, environment, replaced);
	}

	/**
	 * The final word on mods that work together.
	 *
	 * @param loaded   in load order
	 * @param others   the jars that aren't there
	 * @param refused  the mods of jars that can't be used at all, with the reason, of which the result says nothing
	 * @param unusable what is wrong with some of the others, whatever else is there
	 * @param faults   what was found wrong with others beside those that are there
	 */
	public static Resolution explained(List<Candidate> loaded, Collection<Candidate> others, Map<Candidate, String> refused,
			Map<Candidate, String> unusable, Map<Candidate, String> faults, Environment environment, Releases releases) {
		return explained(loaded, others, refused, unusable, faults, Map.of(), there -> environment, releases);
	}

	/**
	 * @param unsure what was found wrong with others beside mods that may not be there; told where no other reason is found
	 * @param beside what is there besides them, where that depends on which mods there are
	 */
	public static Resolution explained(List<Candidate> loaded, Collection<Candidate> others, Map<Candidate, String> refused,
			Map<Candidate, String> unusable, Map<Candidate, String> faults, Map<Candidate, String> unsure,
			Function<Collection<Candidate>, Environment> beside, Releases releases) {
		List<Candidate> out = others.stream().sorted(BY_ID).toList();
		Map<Candidate, String> known = new LinkedHashMap<>();
		refused.keySet().stream().sorted(BY_ID).forEach(candidate -> known.put(candidate, refused.get(candidate)));
		Names names = Names.of(Stream.of(loaded, out, known.keySet()).flatMap(Collection::stream).sorted(BY_ID).toList());
		Explanation explanation = new Explanation(loaded, out, known, beside, names, releases);
		explanation.explain(unusable, faults, unsure);
		List<Rejection> disabled = new ArrayList<>();
		explanation.reasons().forEach((candidate, reason) -> disabled.add(new Rejection(candidate, reason)));
		return new Resolution(loaded, sorted(disabled), explanation.replaced(), List.copyOf(explanation.warnings()));
	}

	private static List<Rejection> sorted(Collection<Rejection> rejections) {
		return rejections.stream().sorted(Comparator.comparing(Rejection::candidate, BY_ID)).toList();
	}

	/** What keeps a jar out whatever else is there, or null. */
	static String unusable(Candidate candidate, Environment environment, Names names) {
		if (tooLong(candidate.file())) return TOO_LONG;
		String reason = replaced(candidate, environment, names);
		return reason != null ? reason : languageProblem(candidate.file(), environment, names);
	}

	/** Whether this jar would be used instead of the other one with the same first mod, for its version. */
	static boolean isNewer(Candidate candidate, Candidate other, Releases releases) {
		return releases.compare(candidate, other) > 0
				&& (!candidate.nested() || other.nested() || !ids(candidate).equals(ids(other)));
	}

	static boolean tooLong(ModFile file) {
		if (file.loaderVersion() != null && file.loaderVersion().length() > MAX_VERSION_LENGTH) return true;
		for (Mod mod : file.mods()) {
			if (mod.version().length() > MAX_VERSION_LENGTH) return true;
			for (Dependency dependency : mod.dependencies()) {
				if (dependency.range().length() > MAX_VERSION_LENGTH) return true;
			}
		}
		return false;
	}

	/** Why the game or a Fabric mod takes this jar's place, or null. */
	private static String replaced(Candidate candidate, Environment environment, Names names) {
		for (Mod mod : candidate.file().mods()) {
			String fabric = FabricMetadata.fabricId(mod.id());
			if (environment.provided().containsKey(mod.id()) || RESERVED.contains(mod.id()) || fabric.equals(OURS) || fabric.startsWith(OURS + "-")) {
				return names.label(mod.id()) + " has the id of something the game already provides";
			}
		}
		for (Mod mod : candidate.file().mods()) {
			if (environment.fabricVersion(mod.id()) != null) {
				return "the Fabric version is used: " + names.label(mod.id()) + " is also installed as a Fabric mod";
			}
		}
		return null;
	}

	/**
	 * One jar for each first mod id, the newest. As in FML, a bundled jar gives way to one in the mods folder with the same
	 * mods, whatever their versions.
	 *
	 * @param usable   sorted by id
	 * @param replaced gets each of the others, with the one that is used
	 */
	private static List<Candidate> newest(List<Candidate> usable, Map<Candidate, Candidate> replaced, Releases releases) {
		Map<String, List<Candidate>> byId = new TreeMap<>();
		for (Candidate candidate : usable) byId.computeIfAbsent(candidate.file().first().id(), id -> new ArrayList<>()).add(candidate);
		List<Candidate> winners = new ArrayList<>();
		byId.forEach((id, copies) -> {
			Set<Set<String>> installed = copies.stream().filter(c -> !c.nested()).map(Resolver::ids).collect(Collectors.toSet());
			Candidate newest = null;
			for (Candidate copy : copies) {
				if (copy.nested() && installed.contains(ids(copy))) continue;
				int compared = newest == null ? 1 : releases.compare(copy, newest);
				if (compared > 0 || compared == 0 && newest.nested() && !copy.nested()) newest = copy;
			}
			Candidate winner = newest;
			winners.add(winner);
			for (Candidate other : copies) {
				if (other != winner) replaced.put(other, winner);
			}
		});
		return winners;
	}

	/** What to tell of these; nothing where a jar bundles a mod that is there in the same version or a newer one. */
	static List<String> twice(Map<Candidate, Candidate> replaced, Names names, Releases releases) {
		List<String> warnings = new ArrayList<>();
		replaced.forEach((other, winner) -> {
			String used = winner.file().first().version();
			String version = other.file().first().version();
			if (other.nested() && releases.compare(other, winner) <= 0) return;
			warnings.add(names.label(winner.file().first().id()) + " is there more than once: " + winner.source() + " (" + used + ") is used and "
					+ other.source() + " (" + version + ") is ignored");
		});
		return warnings;
	}

	static Set<String> ids(Candidate candidate) {
		return candidate.file().mods().stream().map(Mod::id).collect(Collectors.toSet());
	}

	/** Leaves out a jar whose second or later mod is already in another one, which FML refuses. */
	private static List<Candidate> withoutSharedIds(List<Candidate> winners, Names names, Map<Candidate, String> excluded) {
		Map<String, Candidate> owners = new HashMap<>();
		for (Candidate winner : winners) owners.put(winner.file().first().id(), winner);
		List<Candidate> kept = new ArrayList<>();
		for (Candidate winner : winners) {
			Mod shared = winner.file().mods().stream()
					.filter(mod -> owners.getOrDefault(mod.id(), winner) != winner)
					.findFirst().orElse(null);
			if (shared == null) {
				winner.file().mods().forEach(mod -> owners.put(mod.id(), winner));
				kept.add(winner);
			} else {
				excluded.put(winner, shared(names, shared, owners.get(shared.id())));
				owners.remove(winner.file().first().id());
			}
		}
		return kept;
	}

	/** Why a mod that may be fine goes with another of its jar. */
	public static String alsoHolding(Candidate broken, String reason) {
		return "its jar also holds " + broken.file().first().id() + ", which can't be loaded: " + reason;
	}

	/** Why a bundled mod that may be fine goes with the one that brings it. */
	public static String broughtBy(Candidate owner) {
		return "the mod of " + owner.source() + ", which brings it, isn't loaded, and no mod that is loaded needs it";
	}

	static String shared(Names names, Mod mod, Candidate owner) {
		return names.label(mod.id()) + " is also in " + owner.source() + ", and only one jar can provide it";
	}

	private static String languageProblem(ModFile file, Environment environment, Names names) {
		String mod = names.label(file.first().id());
		String loader = Names.shorten(file.loader());
		String version = environment.loaders().get(file.loader());
		if (version == null) {
			String why = environment.missing().get(file.loader());
			return mod + " needs the language loader " + loader + ", which is not available" + (why == null ? "" : ": " + why);
		}
		if (file.loaderVersion() == null) return null;
		try {
			if (environment.rules().inRange("languageloader", file.loader(), file.loaderVersion(), version)) return null;
		} catch (MetadataException e) {
			return mod + " has a broken version range for its language loader " + loader;
		}
		return mod + " needs the language loader " + loader + " " + Versions.describe(file.loaderVersion()) + ", but " + version
				+ " is there";
	}
}
