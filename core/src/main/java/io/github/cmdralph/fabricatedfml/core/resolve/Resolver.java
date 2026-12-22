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

	/** @param unusable jars that are there but won't load, with the reason; those among the candidates are tried all the same */
	public static Resolution resolve(List<Candidate> candidates, Map<Candidate, String> unusable, Environment environment) {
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
		List<Candidate> unique = withoutSharedIds(newest(usable, replaced), names, excluded);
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
		survivors.remove(LoadOrder.cycles(survivors.alive(), environment.listed(), names));
		Set<String> warnings = new TreeSet<>(Rules.discouraged(survivors));
		warnings.addAll(twice(replaced, names));
		return new Resolution(LoadOrder.sort(survivors.alive(), environment.client()), sorted(survivors.rejected()), replaced, List.copyOf(warnings));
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
			Map<Candidate, String> unusable, Map<Candidate, String> faults, Environment environment) {
		List<Candidate> out = others.stream().sorted(BY_ID).toList();
		Map<Candidate, String> known = new LinkedHashMap<>();
		refused.keySet().stream().sorted(BY_ID).forEach(candidate -> known.put(candidate, refused.get(candidate)));
		Names names = Names.of(Stream.of(loaded, out, known.keySet()).flatMap(Collection::stream).sorted(BY_ID).toList());
		Explanation explanation = new Explanation(loaded, out, known, environment, names);
		explanation.explain(unusable, faults);
		List<Rejection> disabled = new ArrayList<>();
		explanation.reasons().forEach((candidate, reason) -> disabled.add(new Rejection(candidate, reason)));
		return new Resolution(loaded, sorted(disabled), explanation.replaced(), List.copyOf(explanation.warnings()));
	}

	/**
	 * Whether all mods of one are in the other too, in no older version, and something is gained: another mod, or a newer
	 * version of one.
	 */
	public static boolean isBetter(List<Candidate> loaded, List<Candidate> than) {
		Map<String, String> versions = versions(loaded);
		Map<String, String> before = versions(than);
		boolean newer = false;
		for (Map.Entry<String, String> mod : before.entrySet()) {
			String version = versions.get(mod.getKey());
			int compared = version == null ? -1 : Versions.compare(version, mod.getValue());
			if (compared < 0) return false;
			if (compared > 0) newer = true;
		}
		return newer || versions.size() > before.size();
	}

	/** Those of the first that aren't among the others, where one of their mods is in a newer version. */
	public static List<Candidate> outdated(List<Candidate> loaded, List<Candidate> now) {
		Map<String, String> versions = versions(now);
		Set<Candidate> there = Set.copyOf(now);
		return loaded.stream().filter(candidate -> !there.contains(candidate) && candidate.file().mods().stream()
				.anyMatch(mod -> versions.containsKey(mod.id()) && Versions.compare(versions.get(mod.id()), mod.version()) > 0)).toList();
	}

	private static Map<String, String> versions(List<Candidate> loaded) {
		Map<String, String> versions = new HashMap<>();
		for (Candidate candidate : loaded) candidate.file().mods().forEach(mod -> versions.put(mod.id(), mod.version()));
		return versions;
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
	static boolean isNewer(Candidate candidate, Candidate other) {
		return Versions.compare(candidate.file().first().version(), other.file().first().version()) > 0
				&& (!candidate.nested() || other.nested() || !ids(candidate).equals(ids(other)));
	}

	private static boolean tooLong(ModFile file) {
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
	 * @param usable   sorted by id, then newest first
	 * @param replaced gets each of the others, with the one that is used
	 */
	private static List<Candidate> newest(List<Candidate> usable, Map<Candidate, Candidate> replaced) {
		Map<String, List<Candidate>> byId = new TreeMap<>();
		for (Candidate candidate : usable) byId.computeIfAbsent(candidate.file().first().id(), id -> new ArrayList<>()).add(candidate);
		List<Candidate> winners = new ArrayList<>();
		byId.forEach((id, copies) -> {
			Set<Set<String>> installed = copies.stream().filter(c -> !c.nested()).map(Resolver::ids).collect(Collectors.toSet());
			// Maven's comparison is no order for odd versions, so nothing can be sorted by it.
			Candidate newest = null;
			for (Candidate copy : copies) {
				if (copy.nested() && installed.contains(ids(copy))) continue;
				int compared = newest == null ? 1 : Versions.compare(copy.file().first().version(), newest.file().first().version());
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
	static List<String> twice(Map<Candidate, Candidate> replaced, Names names) {
		List<String> warnings = new ArrayList<>();
		replaced.forEach((other, winner) -> {
			String used = winner.file().first().version();
			String version = other.file().first().version();
			if (other.nested() && Versions.compare(version, used) <= 0) return;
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

	static String shared(Names names, Mod mod, Candidate owner) {
		return names.label(mod.id()) + " is also in " + owner.source() + ", and only one jar can provide it";
	}

	private static String languageProblem(ModFile file, Environment environment, Names names) {
		String mod = names.label(file.first().id());
		String loader = Names.shorten(file.loader());
		String version = environment.loaders().get(file.loader());
		if (version == null) return mod + " needs the language loader " + loader + ", which is not available";
		if (file.loaderVersion() == null) return null;
		try {
			if (Versions.matches(file.loaderVersion(), version)) return null;
		} catch (MetadataException e) {
			return mod + " has a broken version range for its language loader " + loader;
		}
		return mod + " needs the language loader " + loader + " " + Versions.describe(file.loaderVersion()) + ", but " + version
				+ " is there";
	}
}
