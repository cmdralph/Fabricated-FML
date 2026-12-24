package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As Forge's constructor: the color a hovered slot is lit with, where zero would not light it at all. */
@Mixin(AbstractContainerScreen.class)
abstract class ContainerScreenMixin {
	@Shadow(remap = false)
	protected int slotColor;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$slotColor(CallbackInfo ci) {
		slotColor = -2130706433;
	}
}
