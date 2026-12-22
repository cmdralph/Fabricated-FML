package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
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
	/** What Fabric Loader has under ids of its own. */
	private static final Set<String> RESERVED = Set.of("java", "fabricloader");
	/** Our own mod on Fabric; what we add beside it begins with this and a dash. */
	private static final String OURS = "fabricated-fml";
	private static final Comparator<Candidate> BY_ID = Comparator.<Candidate, String>comparing(c -> c.file().first().id())
			.thenComparing(Candidate::source);

	private Resolver() {
	}

	/** @param unusable jars that are there but won't load, with the reason; not among the candidates */
	public static Resolution resolve(List<Candidate> candidates, Map<Candidate, Fault> unusable, Environment environment) {
		Map<Candidate, Fault> excluded = new LinkedHashMap<>(unusable);
		List<Candidate> usable = new ArrayList<>();
		for (Candidate candidate : candidates.stream().sorted(BY_ID).toList()) {
			if (tooLong(candidate.file())) {
				excluded.put(candidate, new Fault("its mods.toml has a version or version range that is too long"));
			} else {
				usable.add(candidate);
			}
		}
		usable.sort(Comparator.<Candidate, String>comparing(c -> c.file().first().id())
				.thenComparing((a, b) -> Versions.compare(b.file().first().version(), a.file().first().version()))
				.thenComparing(Candidate::nested)
				.thenComparing(Candidate::source)
				.thenComparing(c -> c.file().toString()));
		Names names = Names.of(Stream.concat(candidates.stream(), unusable.keySet().stream()).sorted(BY_ID).toList());
		usable.removeIf(candidate -> {
			String reason = replaced(candidate, environment, names);
			if (reason != null) excluded.put(candidate, new Fault(reason));
			return reason != null;
		});
		Set<String> warnings = new TreeSet<>();
		Map<Candidate, Set<Candidate>> because = new HashMap<>();
		List<Candidate> unique = withoutSharedIds(newest(usable, names, warnings, because), names, excluded);
		unique.removeIf(candidate -> {
			String reason = languageProblem(candidate.file(), environment, names);
			if (reason != null) excluded.put(candidate, new Fault(reason));
			return reason != null;
		});

		Survivors survivors = new Survivors(unique, environment, names, excluded, because);
		survivors.remove(Rules.broken(survivors, Type.REQUIRED));
		survivors.remove(Rules.broken(survivors, Type.OPTIONAL));
		survivors.remove(Rules.broken(survivors, Type.INCOMPATIBLE));
		survivors.remove(LoadOrder.cycles(survivors.alive(), environment.listed(), names));
		warnings.addAll(Rules.discouraged(survivors));
		return new Resolution(LoadOrder.sort(survivors.alive(), environment.client()), sorted(survivors.rejected()),
				List.copyOf(warnings), survivors.because());
	}

	/** Removes these (broken) and everything that needs them, each with a reason naming the cause. */
	public static Resolution without(Resolution resolution, Map<Candidate, Fault> broken, Environment environment) {
		List<Candidate> all = new ArrayList<>(resolution.loaded());
		resolution.disabled().forEach(rejection -> all.add(rejection.candidate()));
		all.sort(BY_ID);
		Survivors survivors = new Survivors(resolution.loaded(), environment, Names.of(all), Map.of(), resolution.because());
		Map<Candidate, Fault> found = new LinkedHashMap<>();
		for (Candidate candidate : resolution.loaded()) {
			Fault fault = broken.get(candidate);
			if (fault != null) found.put(candidate, fault);
		}
		survivors.remove(found);
		List<Rejection> disabled = new ArrayList<>(resolution.disabled());
		disabled.addAll(survivors.rejected());
		return new Resolution(List.copyOf(survivors.alive()), sorted(disabled), resolution.warnings(), survivors.because());
	}

	private static List<Rejection> sorted(Collection<Rejection> rejections) {
		return rejections.stream().sorted(Comparator.comparing(Rejection::candidate, BY_ID)).toList();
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
	 * @param usable  sorted by id, then newest first
	 * @param because gets each of the others, with the one that is used
	 */
	private static List<Candidate> newest(List<Candidate> usable, Names names, Set<String> warnings, Map<Candidate, Set<Candidate>> because) {
		Map<String, List<Candidate>> byId = new TreeMap<>();
		for (Candidate candidate : usable) byId.computeIfAbsent(candidate.file().first().id(), id -> new ArrayList<>()).add(candidate);
		List<Candidate> winners = new ArrayList<>();
		byId.forEach((id, copies) -> {
			Set<Set<String>> installed = copies.stream().filter(c -> !c.nested()).map(Resolver::ids).collect(Collectors.toSet());
			Candidate winner = copies.stream().filter(c -> !c.nested() || !installed.contains(ids(c))).findFirst().orElseThrow();
			winners.add(winner);
			String used = winner.file().first().version();
			for (Candidate other : copies) {
				if (other == winner) continue;
				because.put(other, Set.of(winner));
				String version = other.file().first().version();
				if (other.nested() && Versions.compare(version, used) <= 0) continue;
				warnings.add(names.label(id) + " is there more than once: " + winner.source() + " (" + used + ") is used and "
						+ other.source() + " (" + version + ") is ignored");
			}
		});
		return winners;
	}

	private static Set<String> ids(Candidate candidate) {
		return candidate.file().mods().stream().map(Mod::id).collect(Collectors.toSet());
	}

	/** Leaves out a jar whose second or later mod is already in another one, which FML refuses. */
	private static List<Candidate> withoutSharedIds(List<Candidate> winners, Names names, Map<Candidate, Fault> excluded) {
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
				Candidate owner = owners.get(shared.id());
				excluded.put(winner, new Fault(names.label(shared.id()) + " is also in " + owner.source() + ", and only one jar can provide it", Set.of(owner)));
				owners.remove(winner.file().first().id());
			}
		}
		return kept;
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
