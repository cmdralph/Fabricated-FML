package io.github.cmdralph.fabricatedfml.neoforge.mixin.screen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The open screen is drawn the way NeoForge draws it: the screens layered under it first, and each of them between the
 * events before and after it. The layers are private to NeoForge, so its method draws the open screen too. The priority
 * keeps what Fabric API does around the game's call outside all of it.
 */
@Mixin(value = GameRenderer.class, priority = 500)
abstract class GameRendererMixin {
	@WrapOperation(method = "extractGui", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"))
	private void ffml$drawScreen(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, Operation<Void> original) {
		ClientHooks.drawScreen(screen, graphics, mouseX, mouseY, partialTick);
	}
}
