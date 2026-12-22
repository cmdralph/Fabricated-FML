package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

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
}
