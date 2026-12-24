package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As Forge's constructor: a widget has no color of its own for its text, where zero would draw it black. */
@Mixin(AbstractWidget.class)
abstract class AbstractWidgetMixin {
	@Shadow(remap = false)
	protected int packedFGColor;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$noColor(CallbackInfo ci) {
		packedFGColor = -1;
	}
}
