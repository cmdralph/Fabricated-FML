package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Side;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** Builds candidates and reads results for the resolver's tests. */
final class Mods {
	private Mods() {
	}

	static Mod mod(String id, String version, Dependency... dependencies) {
		return new Mod(id, version, id.toUpperCase(java.util.Locale.ROOT), "", "", "", null, null, List.of(dependencies));
	}

	static Candidate jar(Mod... mods) {
		return jar(mods[0].id() + "-" + mods[0].version() + ".jar", false, mods);
	}

	static Candidate jar(String source, boolean nested, Mod... mods) {
		return new Candidate(new ModFile("javafml", "[1,)", "MIT", List.of(mods), List.of(), List.of()), source, nested, source.split(" > ")[0]);
	}

	static Candidate jar(String id, Dependency... dependencies) {
		return jar(mod(id, "1.0", dependencies));
	}

	static Candidate withLoader(String id, String loader, String range) {
		return new Candidate(new ModFile(loader, range, "MIT", List.of(mod(id, "1.0")), List.of(), List.of()), id + ".jar", false, id + ".jar");
	}

	static Dependency requires(String id) {
		return dependency(id, Type.REQUIRED, "", Ordering.NONE, Side.BOTH);
	}

	static Dependency requires(String id, String range) {
		return dependency(id, Type.REQUIRED, range, Ordering.NONE, Side.BOTH);
	}

	static Dependency optional(String id, String range) {
		return dependency(id, Type.OPTIONAL, range, Ordering.NONE, Side.BOTH);
	}

	static Dependency incompatible(String id, String range) {
		return dependency(id, Type.INCOMPATIBLE, range, Ordering.NONE, Side.BOTH);
	}

	static Dependency discouraged(String id) {
		return dependency(id, Type.DISCOURAGED, "", Ordering.NONE, Side.BOTH);
	}

	static Dependency after(String id) {
		return dependency(id, Type.OPTIONAL, "", Ordering.AFTER, Side.BOTH);
	}

	static Dependency before(String id) {
		return dependency(id, Type.OPTIONAL, "", Ordering.BEFORE, Side.BOTH);
	}

	static Dependency dependency(String id, Type type, String range, Ordering ordering, Side side) {
		return new Dependency(id, type, range, "", ordering, side);
	}

	static Environment server() {
		return environment(false, Map.of());
	}

	static Environment environment(boolean client, Map<String, String> fabric) {
		return new Environment(client, Map.of("minecraft", "26.3", "neoforge", "26.3.1"), fabric, Map.of("javafml", "12.0"));
	}

	static Resolution resolve(Candidate... candidates) {
		return resolve(Arrays.asList(candidates), Map.of(), server());
	}

	/** Where these are all there are. */
	static Resolution resolve(List<Candidate> candidates, Map<Candidate, String> unusable, Environment environment) {
		return Resolver.resolve(candidates, unusable, environment, Releases.of(candidates));
	}

	/** By id. */
	static List<String> loaded(Resolution resolution) {
		return order(resolution).stream().sorted().toList();
	}

	static List<String> order(Resolution resolution) {
		return resolution.loaded().stream().map(c -> c.file().first().id()).toList();
	}

	static List<String> disabled(Resolution resolution) {
		return resolution.disabled().stream().map(r -> r.candidate().file().first().id()).toList();
	}

	static String reason(Resolution resolution, String id) {
		return resolution.disabled().stream().filter(r -> r.candidate().file().first().id().equals(id)).map(Rejection::reason)
				.findFirst().orElseThrow(() -> new AssertionError(id + " is not disabled: " + resolution));
	}

	static List<Candidate> shuffled(List<Candidate> candidates, long seed) {
		List<Candidate> copy = new ArrayList<>(candidates);
		Collections.shuffle(copy, new java.util.Random(seed));
		return copy;
	}
}
