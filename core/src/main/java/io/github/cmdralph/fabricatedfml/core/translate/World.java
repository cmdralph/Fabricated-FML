package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;

/**
 * Everything the mods will run with.
 *
 * @param game      the game's classes, untouched
 * @param base      the platform's runtime library and all libraries
 * @param mods      the classes of all mods, the platform's and Fabric's
 * @param tweaks    what the platform and the Fabric mods open in the game
 * @param additions what their mixins add to the game's classes, as {@code ClassIndex} takes it
 * @param fabric    whether a Fabric mod has classes in a package, or in one below it
 * @param packages  whether the game, its libraries or the platform have classes in a package, or in one below it
 */
public record World(ClassBytesSource game, ClassBytesSource base, ClassBytesSource mods, ClassTweaks tweaks, Map<String, List<String>> additions,
		Predicate<String> fabric, Predicate<String> packages) {
	public World {
		additions = Map.copyOf(additions);
	}

	/** This world with what more mixins add to its classes. */
	public World adding(List<Map<String, List<String>>> more) {
		Map<String, List<String>> all = new HashMap<>(additions);
		for (Map<String, List<String>> one : more) {
			one.forEach((target, members) -> all.merge(target, members, (before, added) -> Stream.concat(before.stream(), added.stream()).toList()));
		}
		return new World(game, base, mods, tweaks, all, fabric, packages);
	}
}
