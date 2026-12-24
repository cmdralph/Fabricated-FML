package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.resolve.Survivors.Present;

/** What FML checks about each dependency on this side, and how a broken one reads. */
final class Rules {
	/** The mods that are there. */
	interface Mods {
		/** The one with this id, or null; its version is the one to compare with {@code range}. */
		Present find(String id, String range);
	}

	/** For each jar; a small one can hold tens of thousands. */
	private static final int MAX_WARNINGS = 20;

	private Rules() {
	}

	/** The living jars that break a dependency of this type, with the reason. */
	static Map<Candidate, String> broken(Survivors survivors, Type type) {
		Map<Candidate, String> broken = new LinkedHashMap<>();
		check(survivors, type, broken::putIfAbsent);
		return broken;
	}

	/** The discouraged mods that are there; of a jar that names very many, some. */
	static List<String> discouraged(Survivors survivors) {
		List<String> warnings = new ArrayList<>();
		Map<String, Integer> found = new LinkedHashMap<>();
		check(survivors, Type.DISCOURAGED, (candidate, warning) -> {
			if (found.merge(candidate.jar(), 1, Integer::sum) <= MAX_WARNINGS) warnings.add(warning);
		});
		found.forEach((jar, count) -> {
			if (count > MAX_WARNINGS) warnings.add(jar + " has " + (count - MAX_WARNINGS) + " more warnings of this kind");
		});
		return warnings;
	}

	private static void check(Survivors survivors, Type type, BiConsumer<Candidate, String> found) {
		for (Candidate candidate : survivors.alive()) {
			for (Mod mod : candidate.file().mods()) {
				for (Dependency dependency : mod.dependencies()) {
					if (dependency.type() != type || !dependency.side().includes(survivors.environment.client())) continue;
					String cause = survivors.cause(dependency.id());
					boolean isDisabled = type == Type.REQUIRED && cause != null && survivors.find(dependency.id(), "") == null;
					String problem = isDisabled ? disabled(survivors.names, mod, dependency.id(), cause)
							: problem(survivors.environment.rules(), survivors, survivors.names, mod, dependency);
					if (problem != null) found.accept(candidate, problem);
				}
			}
		}
	}

	static String disabled(Names names, Mod mod, String dependency, String cause) {
		return names.label(mod.id()) + " needs " + names.label(dependency) + ", which is disabled: " + cause;
	}

	/** What is wrong with a mod's dependency among these, or null. */
	static String problem(PlatformRules rules, Mods mods, Names names, Mod mod, Dependency dependency) {
		String owner = names.label(mod.id());
		String target = names.label(dependency.id());
		Present present = mods.find(dependency.id(), dependency.range());
		if (present == null) {
			if (dependency.type() != Type.REQUIRED) return null;
			return owner + " needs " + target + wanted(dependency.range()) + ", which is not installed";
		}
		boolean inRange;
		try {
			inRange = takes(rules, dependency, present.version());
		} catch (MetadataException e) {
			return owner + " has a broken version range for " + target;
		}
		String found = Names.shorten(present.shown());
		return switch (dependency.type()) {
			case REQUIRED -> inRange ? null
					: owner + " needs " + target + wanted(dependency.range()) + ", but " + found + " is installed";
			case OPTIONAL -> inRange ? null
					: owner + " only works with " + target + wanted(dependency.range()) + ", but " + found + " is installed";
			case INCOMPATIBLE -> inRange ? owner + " can't be used with " + target + " " + found + said(dependency) : null;
			case DISCOURAGED -> inRange ? owner + " advises against using it with " + target + " " + found + said(dependency) : null;
		};
	}

	/** Whether that version is as asked for, or it can't be told what is. */
	static boolean isIn(PlatformRules rules, Dependency dependency, String version) {
		try {
			return takes(rules, dependency, version);
		} catch (MetadataException e) {
			return true;
		}
	}

	private static boolean takes(PlatformRules rules, Dependency dependency, String version) throws MetadataException {
		return version.equals(Environment.NO_VERSION) || rules.inRange("mod", dependency.id(), dependency.range(), version);
	}

	private static String wanted(String range) {
		String words = Versions.describe(range);
		return words.equals("any version") ? "" : " " + words;
	}

	private static String said(Dependency dependency) {
		return dependency.reason().isBlank() ? "" : " (it says: " + Names.shorten(dependency.reason()) + ")";
	}
}
