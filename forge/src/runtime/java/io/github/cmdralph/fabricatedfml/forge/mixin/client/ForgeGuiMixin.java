package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge's HUD class is the one the game holds, since mods cast to it, but the game draws: Forge's own drawing method draws
 * every element itself, so what Fabric mods put into the game's would never run. Forge's events around the whole HUD and
 * the heights mods place their bars by are kept here; those around each element are the HUD seam's.
 */
@Mixin(ForgeGui.class)
abstract class ForgeGuiMixin extends Gui {
	@Shadow
	public int leftHeight;

	@Shadow
	public int rightHeight;

	@Shadow
	private Font font;

	private ForgeGuiMixin(Minecraft minecraft, ItemRenderer itemRenderer) {
		super(minecraft, itemRenderer);
	}

	@WrapMethod(method = "render")
	private void ffml$drawGameHud(GuiGraphics graphics, float partialTick, Operation<Void> forge) {
		Minecraft game = Minecraft.getInstance();
		leftHeight = 39;
		rightHeight = 39;
		// Forge's text drawing, which mods' overlays may call, reads it
		font = game.font;
		if (MinecraftForge.EVENT_BUS.post(new RenderGuiEvent.Pre(game.getWindow(), graphics, partialTick))) return;
		super.render(graphics, partialTick);
		MinecraftForge.EVENT_BUS.post(new RenderGuiEvent.Post(game.getWindow(), graphics, partialTick));
	}

	/** Forge's version pops the profiler once more than the game's method pushes it. */
	@WrapWithCondition(method = "renderJumpMeter", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;pop()V"))
	private boolean ffml$keepProfiler(ProfilerFiller profiler) {
		return false;
	}
}
