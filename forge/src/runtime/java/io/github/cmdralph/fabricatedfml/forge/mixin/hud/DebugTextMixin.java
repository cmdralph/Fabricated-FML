package io.github.cmdralph.fabricatedfml.forge.mixin.hud;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.HudOverlays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/** Mods change the lines of the debug screen in Forge's event, which takes both sides at once. */
@Mixin(DebugScreenOverlay.class)
abstract class DebugTextMixin {
	/** The right side, between the event and the game drawing it. */
	@Unique
	private List<String> ffml$right;

	@Shadow
	protected abstract List<String> getSystemInformation();

	@WrapOperation(method = "drawGameInformation", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;getGameInformation()Ljava/util/List;"))
	private List<String> ffml$customizeLines(DebugScreenOverlay debug, Operation<List<String>> original, GuiGraphics graphics) {
		ArrayList<String> left = new ArrayList<>(original.call(debug));
		ArrayList<String> right = new ArrayList<>(getSystemInformation());
		Minecraft game = Minecraft.getInstance();
		HudOverlays.ask(VanillaGuiOverlay.DEBUG_TEXT,
				new CustomizeGuiOverlayEvent.DebugText(game.getWindow(), graphics, game.getFrameTime(), left, right));
		ffml$right = right;
		return left;
	}

	@WrapOperation(method = "drawSystemInformation", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;getSystemInformation()Ljava/util/List;"))
	private List<String> ffml$customizedRight(DebugScreenOverlay debug, Operation<List<String>> original) {
		List<String> right = ffml$right;
		ffml$right = null;
		return right != null ? right : original.call(debug);
	}
}
