package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.google.common.collect.ImmutableMap;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.DimensionSpecialEffectsManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * The game goes on looking dimension effects up in its own table, so what Forge's mods registered is put into it. Forge's
 * table starts with effects of the game's own classes for the game's dimensions, which would undo what a Fabric mod put
 * there; those are left out.
 */
@Mixin(value = DimensionSpecialEffectsManager.class, remap = false)
abstract class DimensionSpecialEffectsManagerMixin {
	@Shadow
	private static ImmutableMap<ResourceLocation, DimensionSpecialEffects> EFFECTS;

	@Inject(method = "init", at = @At("TAIL"))
	private static void ffml$intoGame(CallbackInfo ci) {
		Map<ResourceLocation, DimensionSpecialEffects> game = DimensionEffectsAccess.ffml$effects();
		EFFECTS.forEach((dimension, effects) -> {
			Class<?> type = effects.getClass();
			boolean games = type == DimensionSpecialEffects.OverworldEffects.class || type == DimensionSpecialEffects.NetherEffects.class
					|| type == DimensionSpecialEffects.EndEffects.class;
			if (!games || !game.containsKey(dimension)) game.put(dimension, effects);
		});
	}
}
