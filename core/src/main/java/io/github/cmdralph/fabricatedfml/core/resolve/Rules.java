package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.resolve.Survivors.Present;

/** What FML checks about each dependency on this side, and how a broken one reads. */
final class Rules {
	private Rules() {
	}

	/** The living jars that break a dependency of this type, with the reason. */
	static Map<Candidate, Fault> broken(Survivors survivors, Type type) {
		Map<Candidate, Fault> broken = new LinkedHashMap<>();
		check(survivors, type, broken::putIfAbsent);
		return broken;
	}

	/** Every discouraged mod that is there. */
	static List<String> discouraged(Survivors survivors) {
		List<String> warnings = new ArrayList<>();
		check(survivors, Type.DISCOURAGED, (candidate, warning) -> warnings.add(warning.reason()));
		return warnings;
	}

	private static void check(Survivors survivors, Type type, BiConsumer<Candidate, Fault> found) {
		for (Candidate candidate : survivors.alive()) {
			for (Mod mod : candidate.file().mods()) {
				for (Dependency dependency : mod.dependencies()) {
					if (dependency.type() != type || !dependency.side().includes(survivors.environment.client())) continue;
					Fault problem = problem(survivors, mod, dependency);
					if (problem != null) found.accept(candidate, problem);
				}
			}
		}
	}

	private static Fault problem(Survivors survivors, Mod mod, Dependency dependency) {
		String owner = survivors.names.label(mod.id());
		String target = survivors.names.label(dependency.id());
		Present present = survivors.find(dependency.id(), dependency.range());
		if (present == null) {
			if (dependency.type() != Type.REQUIRED) return null;
			Fault cause = survivors.cause(dependency.id());
			if (cause != null) return survivors.disabledDependency(mod, dependency.id(), cause);
			return new Fault(owner + " needs " + target + wanted(dependency.range()) + ", which is not installed");
		}
		boolean inRange;
		try {
			inRange = present.version().equals(Environment.NO_VERSION) || Versions.matches(dependency.range(), present.version());
		} catch (MetadataException e) {
			return new Fault(owner + " has a broken version range for " + target);
		}
		String found = Names.shorten(present.shown());
		String reason = switch (dependency.type()) {
			case REQUIRED -> inRange ? null
					: owner + " needs " + target + wanted(dependency.range()) + ", but " + found + " is installed";
			case OPTIONAL -> inRange ? null
					: owner + " only works with " + target + wanted(dependency.range()) + ", but " + found + " is installed";
			case INCOMPATIBLE -> inRange ? owner + " can't be used with " + target + " " + found + said(dependency) : null;
			case DISCOURAGED -> inRange ? owner + " advises against using it with " + target + " " + found + said(dependency) : null;
		};
		if (reason == null) return null;
		// One that requires it can't do without it either, unless there is another.
		boolean alone = dependency.type() == Type.REQUIRED && !survivors.isContested(dependency.id());
		return new Fault(reason, alone || present.from() == null ? Set.of() : Set.of(present.from()));
	}

	private static String wanted(String range) {
		String words = Versions.describe(range);
		return words.equals("any version") ? "" : " " + words;
	}

	private static String said(Dependency dependency) {
		return dependency.reason().isBlank() ? "" : " (it says: " + Names.shorten(dependency.reason()) + ")";
	}
}
