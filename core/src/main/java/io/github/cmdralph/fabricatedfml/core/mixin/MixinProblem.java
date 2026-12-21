package io.github.cmdralph.fabricatedfml.core.mixin;

/**
 * Something a mod's mixins would do wrong against the game as it will be.
 *
 * @param broken  certain to stop the game or the mod; otherwise the mod loads, perhaps without the feature
 * @param config  the mixin config's name
 * @param mixin   the mixin class (internal name), empty where the config as a whole is meant
 * @param target  the target class (internal name), empty where no single target is meant
 * @param message what is wrong
 */
public record MixinProblem(boolean broken, String config, String mixin, String target, String message) {
}
