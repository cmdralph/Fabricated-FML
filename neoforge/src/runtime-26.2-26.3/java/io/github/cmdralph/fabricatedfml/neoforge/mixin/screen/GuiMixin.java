package io.github.cmdralph.fabricatedfml.neoforge.mixin.screen;

import java.util.Stack;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The screens a mod layers under the open one are drawn, and each screen is drawn between NeoForge's events. The
 * priority keeps what Fabric API does around the game's call outside all of it, so its events come first and last.
 */
@Mixin(value = Gui.class, priority = 500)
abstract class GuiMixin {
	/** A layer is drawn with nothing under it. */
	@Unique
	private static final Stack<Screen> ffml$NONE = new Stack<>();

	@Shadow
	@Final
	private Stack<Screen> screenLayers;

	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"))
	private void ffml$drawScreen(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, Operation<Void> original) {
		for (Screen layer : screenLayers) {
			// A layer must not show its controls as under the mouse.
			ClientHooks.extractScreen(layer, ffml$NONE, graphics, Integer.MAX_VALUE, Integer.MAX_VALUE, partialTick);
			graphics.nextStratum();
		}
		if (!NeoForge.EVENT_BUS.post(new ScreenEvent.Render.Pre(screen, graphics, mouseX, mouseY, partialTick)).isCanceled()) {
			original.call(screen, graphics, mouseX, mouseY, partialTick);
		}
		NeoForge.EVENT_BUS.post(new ScreenEvent.Render.Post(screen, graphics, mouseX, mouseY, partialTick));
	}
}
