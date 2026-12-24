package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.joml.Matrix4f;

/**
 * A sky of the mod's own, which does not set the sky's fog itself and finds it set. It stands in for the overworld's, and
 * draws nothing for the few frames in which it is asked to.
 */
final class SkyCheck {
	private static boolean armed;
	private static boolean asked;
	private static float fogStart;

	private SkyCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterDimensionSpecialEffectsEvent.class,
				event -> event.register(BuiltinDimensionTypes.OVERWORLD_EFFECTS, new DimensionSpecialEffects.OverworldEffects() {
					@Override
					public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack poseStack, Camera camera,
							Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
						if (!armed) return false;
						fogStart = RenderSystem.getShaderFogStart();
						asked = true;
						return true;
					}
				}));
		ClientChecks.step("skyfog", (minecraft, level, tick) -> {
			if (tick == 0) {
				armed = true;
				asked = false;
				return false;
			}
			if (!asked && tick < 100) return false;
			armed = false;
			// The sky's fog begins at the camera; with fog off it begins farther than anything is.
			Checks.report("skyfog", level, !asked ? "the mod's sky was never asked for"
					: fogStart == 0 ? null : "the sky's fog began at " + fogStart + " as the mod's sky was drawn");
			return true;
		});
	}
}
