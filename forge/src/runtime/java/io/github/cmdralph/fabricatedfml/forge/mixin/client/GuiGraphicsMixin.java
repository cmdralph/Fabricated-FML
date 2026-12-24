package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's constructors stay, so what Forge added to them is done here: without it the stack a tooltip is of is null where
 * Forge's events expect an empty one.
 */
@Mixin(GuiGraphics.class)
abstract class GuiGraphicsMixin {
	@Shadow(remap = false)
	private ItemStack tooltipStack;

	@Inject(method = "<init>*", at = @At("TAIL"))
	private void ffml$noStack(CallbackInfo ci) {
		tooltipStack = ItemStack.EMPTY;
	}
}
