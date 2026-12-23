package io.github.cmdralph.fabricatedfml.neoforge.mixin.hud;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.HudLayers;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.spectator.SpectatorGui;
import net.minecraft.client.gui.contextualbar.ContextualBarRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.gui.GuiLayerManager;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's HUD layers around the game's HUD: see {@link HudLayers}. The low priority puts this inside Fabric API's
 * changes to the elements, which so still happen when a mod cancels or replaces the game's one.
 */
@Mixin(value = Gui.class, priority = 500)
abstract class HudMixin {
	@Unique
	private static final String FRAME = "extractRenderState";

	@Unique
	private static final String STATUS = "extractHotbarAndDecorations";

	@Unique
	private static final String HEALTH = "extractPlayerHealth";

	@Unique
	private static final String HUD = "Lnet/minecraft/client/gui/Gui;";

	@Unique
	private static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";

	@Unique
	private static final String LAYER = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V";

	@Unique
	private static final String BAR = "Lnet/minecraft/client/gui/contextualbar/ContextualBarRenderer;";

	@Shadow
	@Final
	private GuiLayerManager layerManager;

	@Shadow
	public int leftHeight;

	@Shadow
	public int rightHeight;

	@Unique
	private HudLayers ffml$layers;
	/** Whether the game has drawn air bubbles in this frame; NeoForge asks about more fluids than water. */
	@Unique
	private boolean ffml$drewAir;

	@Shadow
	public void initModdedOverlays() {
		throw new AssertionError();
	}

	@Shadow
	private LivingEntity getPlayerVehicleWithHealth() {
		throw new AssertionError();
	}

	@Shadow
	private int getVehicleMaxHearts(LivingEntity vehicle) {
		throw new AssertionError();
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$games(CallbackInfo info) {
		// NeoForge's constructor, which the seam brings in, has registered the game's layers by now.
		ffml$layers = new HudLayers(((HudLayerManagerAccess) (Object) layerManager).ffml$layers());
	}

	@Inject(method = FRAME, at = @At("HEAD"))
	private void ffml$frame(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo info) {
		if (!((HudLayerManagerAccess) (Object) layerManager).ffml$initialized()) {
			initModdedOverlays();
		}

		leftHeight = HudLayers.BARS;
		rightHeight = HudLayers.BARS;
		ffml$layers.frame(graphics, delta);
	}

	@Inject(method = FRAME, at = @At("TAIL"))
	private void ffml$finish(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo info) {
		ffml$layers.finish();
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractCameraOverlays" + LAYER))
	private void ffml$cameraOverlays(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.CAMERA_OVERLAYS)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractCrosshair" + LAYER))
	private void ffml$crosshair(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.CROSSHAIR)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = GRAPHICS + "nextStratum()V"))
	private void ffml$afterCamera(GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.AFTER_CAMERA_DECORATIONS)) {
			original.call(graphics);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;extractHotbar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$spectatorHotbar(SpectatorGui spectator, GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.HOTBAR)) {
			original.call(spectator, graphics);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = HUD + "extractItemHotbar" + LAYER))
	private void ffml$hotbar(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.HOTBAR)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	/* The status bars, moved up by what layers of mods took below them, and counted as NeoForge counts them. */

	@WrapOperation(method = HEALTH, at = @At(value = "INVOKE", target = HUD + "extractArmor(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;IIII)V"))
	private void ffml$armor(GuiGraphicsExtractor graphics, Player player, int y, int rows, int rowHeight, int x, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.ARMOR_LEVEL, VanillaGuiLayers.PLAYER_HEALTH)) {
			ffml$layers.raiseLeft(leftHeight);
			original.call(graphics, player, y, rows, rowHeight, x);
			ffml$layers.lower();

			if (player.getArmorValue() > 0) {
				leftHeight += 10;
				ffml$layers.tookLeft(10);
			}

			ffml$layers.end();
		}
	}

	@WrapOperation(method = HEALTH, at = @At(value = "INVOKE", target = HUD + "extractHearts(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;IIIIFIIIZ)V"))
	private void ffml$hearts(Gui hud, GuiGraphicsExtractor graphics, Player player, int x, int y, int rowHeight, int heartOffset, float maxHealth, int health, int oldHealth, int absorption, boolean blink, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.PLAYER_HEALTH)) {
			ffml$layers.raiseLeft(leftHeight);
			original.call(hud, graphics, player, x, y, rowHeight, heartOffset, maxHealth, health, oldHealth, absorption, blink);
			ffml$layers.lower();
			int height = (Mth.ceil((maxHealth + absorption) / 2.0F / 10.0F) - 1) * rowHeight + 10;
			leftHeight += height;
			ffml$layers.tookLeft(height);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = HEALTH, at = @At(value = "INVOKE", target = HUD + "extractFood(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;II)V"))
	private void ffml$food(Gui hud, GuiGraphicsExtractor graphics, Player player, int y, int x, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.FOOD_LEVEL)) {
			ffml$layers.raiseRight(rightHeight);
			original.call(hud, graphics, player, y, x);
			ffml$layers.lower();
			rightHeight += 10;
			ffml$layers.tookRight(10);
			ffml$layers.end();
		}
	}

	@Inject(method = "extractAirBubbles", at = @At(value = "INVOKE", target = HUD + "getAirBubbleYLine(II)I"))
	private void ffml$drawsAir(CallbackInfo info) {
		ffml$drewAir = true;
	}

	@WrapOperation(method = HEALTH, at = @At(value = "INVOKE", target = HUD + "extractAirBubbles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/player/Player;III)V"))
	private void ffml$air(Gui hud, GuiGraphicsExtractor graphics, Player player, int vehicleHearts, int y, int x, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.AIR_LEVEL, VanillaGuiLayers.VEHICLE_HEALTH)) {
			ffml$layers.raiseRight(rightHeight);
			ffml$drewAir = false;
			original.call(hud, graphics, player, vehicleHearts, y, x);
			ffml$layers.lower();

			if (ffml$drewAir) {
				rightHeight += 10;
				ffml$layers.tookRight(10);
			}

			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = HUD + "extractVehicleHealth(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$vehicleHealth(Gui hud, GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.VEHICLE_HEALTH)) {
			ffml$layers.raiseRight(rightHeight);
			original.call(hud, graphics);
			ffml$layers.lower();
			int height = 10 * Mth.ceil(getVehicleMaxHearts(getPlayerVehicleWithHealth()) / 10.0F);
			rightHeight += height;
			ffml$layers.tookRight(height);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = BAR + "extractBackground" + LAYER))
	private void ffml$barBackground(ContextualBarRenderer bar, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.CONTEXTUAL_INFO_BAR_BACKGROUND)) {
			original.call(bar, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = BAR + "extractExperienceLevel(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;I)V"))
	private void ffml$experienceLevel(GuiGraphicsExtractor graphics, Font font, int level, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.EXPERIENCE_LEVEL)) {
			original.call(graphics, font, level);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = BAR + "extractRenderState" + LAYER))
	private void ffml$bar(ContextualBarRenderer bar, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.CONTEXTUAL_INFO_BAR)) {
			original.call(bar, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = HUD + "extractSelectedItemName(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$selectedItemName(Gui hud, GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.SELECTED_ITEM_NAME)) {
			// NeoForge keeps the name above the bars too.
			ffml$layers.raise(Math.max(leftHeight, rightHeight) - 59);
			original.call(hud, graphics);
			ffml$layers.lower();
			ffml$layers.end();
		}
	}

	@WrapOperation(method = STATUS, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;extractAction(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
	private void ffml$spectatorTooltip(SpectatorGui spectator, GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.SPECTATOR_TOOLTIP)) {
			original.call(spectator, graphics);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractEffects" + LAYER))
	private void ffml$effects(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.EFFECTS)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractBossOverlay" + LAYER))
	private void ffml$bossOverlay(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.BOSS_OVERLAY)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractSleepOverlay" + LAYER))
	private void ffml$sleepOverlay(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.SLEEP_OVERLAY)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractDemoOverlay" + LAYER))
	private void ffml$demoOverlay(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.DEMO_OVERLAY)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractScoreboardSidebar" + LAYER))
	private void ffml$scoreboard(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.SCOREBOARD_SIDEBAR)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractOverlayMessage" + LAYER))
	private void ffml$overlayMessage(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.OVERLAY_MESSAGE)) {
			// NeoForge keeps the message above the bars.
			ffml$layers.raise(Math.max(leftHeight, rightHeight) + 9 - 68);
			original.call(hud, graphics, delta);
			ffml$layers.lower();
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractTitle" + LAYER))
	private void ffml$title(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.TITLE)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractChat" + LAYER))
	private void ffml$chat(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.CHAT)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractTabList" + LAYER))
	private void ffml$tabList(Gui hud, GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.TAB_LIST)) {
			original.call(hud, graphics, delta);
			ffml$layers.end();
		}
	}

	@WrapOperation(method = FRAME, at = @At(value = "INVOKE", target = HUD + "extractSubtitleOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Z)V"))
	private void ffml$subtitles(Gui hud, GuiGraphicsExtractor graphics, boolean deferred, Operation<Void> original) {
		if (ffml$layers.begin(VanillaGuiLayers.SUBTITLE_OVERLAY)) {
			original.call(hud, graphics, deferred);
			ffml$layers.end();
		}
	}
}
