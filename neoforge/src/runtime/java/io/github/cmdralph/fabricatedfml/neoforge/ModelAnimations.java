package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.neoforged.neoforge.client.entity.animation.json.AnimationLoader;

/**
 * The entity animations from data files that the models being baked may ask for. NeoForge hands them through the
 * game's reload of models as a parameter; that method stays the game's, so they wait here. Reloads don't overlap.
 */
public final class ModelAnimations {
	private static volatile AnimationLoader.PendingAnimations pending = AnimationLoader.PendingAnimations.EMPTY;

	private ModelAnimations() {
	}

	public static void reloading(PreparableReloadListener.SharedState state) {
		pending = state.get(AnimationLoader.STATE_KEY);
	}

	public static AnimationLoader.PendingAnimations pending() {
		return pending;
	}
}
