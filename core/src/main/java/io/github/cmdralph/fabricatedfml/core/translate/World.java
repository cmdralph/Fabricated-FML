package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.List;
import java.util.Map;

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
 */
public record World(ClassBytesSource game, ClassBytesSource base, ClassBytesSource mods, ClassTweaks tweaks, Map<String, List<String>> additions) {
	public World {
		additions = Map.copyOf(additions);
	}
}
