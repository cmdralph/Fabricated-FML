package io.github.cmdralph.fabricatedfml.neoforge.mixin.hud;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.HudLayers;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.spectator.SpectatorGui;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The spectator's hotbar and the text above it, which the HUD draws with one call, are two layers. */
@Mixin(SpectatorGui.class)
abstract class SpectatorGuiMixin {
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;extractHotbar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$hotbar(SpectatorGui spectator, GuiGraphicsExtractor graphics, Operation<Void> original) {
		HudLayers layers = HudLayers.shown();

		if (layers.begin(VanillaHudLayers.HOTBAR)) {
			original.call(spectator, graphics);
			layers.end();
		}
	}

	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;extractAction(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$tooltip(SpectatorGui spectator, GuiGraphicsExtractor graphics, Operation<Void> original) {
		HudLayers layers = HudLayers.shown();

		if (layers.begin(VanillaHudLayers.SPECTATOR_TOOLTIP)) {
			original.call(spectator, graphics);
			layers.end();
		}
	}
}
