package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.HudBarsCheck;
import io.github.cmdralph.fabricatedfml.testmod.HudListenersCheck;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class HudGuiMixin {
	@Inject(method = "renderCrosshair", at = @At("HEAD"))
	private void ffmltest$crosshair(CallbackInfo info) {
		HudListenersCheck.crosshair();
	}

	@Inject(method = "renderExperienceBar", at = @At("HEAD"))
	private void ffmltest$experienceBar(CallbackInfo info) {
		HudBarsCheck.experienceBar();
	}

	@Inject(method = "renderHearts", at = @At("HEAD"))
	private void ffmltest$hearts(CallbackInfo info) {
		HudBarsCheck.hearts();
	}
}
