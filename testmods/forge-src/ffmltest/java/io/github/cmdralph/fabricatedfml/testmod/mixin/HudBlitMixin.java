package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.HudBarsCheck;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
abstract class HudBlitMixin {
	/** Where on the screen an icon of the game's sheet lands, moved or not. */
	@Inject(method = "blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V", at = @At("HEAD"))
	private void ffmltest$icon(ResourceLocation texture, int x, int y, int u, int v, int width, int height, CallbackInfo info) {
		if (!texture.getPath().equals("textures/gui/icons.png")) return;
		HudBarsCheck.blitted(u, v, y + Math.round(((GuiGraphics) (Object) this).pose().last().pose().m31()));
	}
}
