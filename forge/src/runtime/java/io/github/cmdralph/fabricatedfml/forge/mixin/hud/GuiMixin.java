package io.github.cmdralph.fabricatedfml.forge.mixin.hud;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.HudOverlays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.client.gui.components.spectator.SpectatorGui;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PlayerRideableJumping;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's events around each element of the HUD the game draws, what mods added to Forge's list drawn in between, and the
 * heights of the bars as Forge counts them. Where Forge's changes run a mod's code in the game's drawing of an element, a
 * failure there ends that element only, as on Forge.
 */
@Mixin(Gui.class)
abstract class GuiMixin {
	/** What a mod's listener left of the health bar, the armor, the food, the air, the action bar text and the title. */
	@Unique
	private boolean ffml$health;
	@Unique
	private boolean ffml$armor;
	@Unique
	private boolean ffml$food;
	@Unique
	private boolean ffml$air;
	@Unique
	private boolean ffml$airDrawn;
	@Unique
	private boolean ffml$record;
	@Unique
	private boolean ffml$title;
	/** Whether the game draws the food this frame, which it does without a mount. */
	@Unique
	private boolean ffml$onFoot;
	/**
	 * How far mods have moved the bars up from where the game puts them: the game counts no heights, so each of its bars
	 * takes the difference between Forge's height and what its own bars make of it. Less than nothing when one is cancelled.
	 */
	@Unique
	private int ffml$healthUp;
	@Unique
	private int ffml$iconsUp;
	/** Where Forge starts counting the heights of the bars, from the bottom of the screen. */
	@Unique
	private static final int ffml$FIRST_ROW = 39;

	@Inject(method = "render", at = @At("HEAD"))
	private void ffml$beginOverlays(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		ffml$airDrawn = false; // no bars of the player's are drawn in creative
		if ((Object) this instanceof ForgeGui forge) HudOverlays.begin(forge, graphics, partialTick);
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void ffml$endOverlays(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		HudOverlays.end();
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderVignette(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/entity/Entity;)V"))
	private void ffml$vignette(Gui hud, GuiGraphics graphics, Entity entity, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.VIGNETTE)) return;
		original.call(hud, graphics, entity);
		HudOverlays.after(VanillaGuiOverlay.VIGNETTE);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderSpyglassOverlay(Lnet/minecraft/client/gui/GuiGraphics;F)V"))
	private void ffml$spyglass(Gui hud, GuiGraphics graphics, float scale, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.SPYGLASS)) return;
		original.call(hud, graphics, scale);
		HudOverlays.after(VanillaGuiOverlay.SPYGLASS);
	}

	/** The pumpkin. A mod's helmet overlay is drawn when the list passes the helmet's entry. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/gui/Gui;renderTextureOverlay(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;F)V"))
	private void ffml$pumpkin(Gui hud, GuiGraphics graphics, ResourceLocation texture, float alpha, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.HELMET)) return;
		original.call(hud, graphics, texture, alpha);
		HudOverlays.after(VanillaGuiOverlay.HELMET);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/gui/Gui;renderTextureOverlay(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;F)V"))
	private void ffml$frostbite(Gui hud, GuiGraphics graphics, ResourceLocation texture, float alpha, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.FROSTBITE)) return;
		original.call(hud, graphics, texture, alpha);
		HudOverlays.after(VanillaGuiOverlay.FROSTBITE);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderPortalOverlay(Lnet/minecraft/client/gui/GuiGraphics;F)V"))
	private void ffml$portal(Gui hud, GuiGraphics graphics, float alpha, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.PORTAL)) return;
		original.call(hud, graphics, alpha);
		HudOverlays.after(VanillaGuiOverlay.PORTAL);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;renderHotbar(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$spectatorHotbar(SpectatorGui spectator, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.HOTBAR)) return;
		original.call(spectator, graphics);
		HudOverlays.after(VanillaGuiOverlay.HOTBAR);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderHotbar(FLnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$hotbar(Gui hud, float partialTick, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.HOTBAR)) return;
		try {
			original.call(hud, partialTick, graphics);
		} catch (RuntimeException e) {
			HudOverlays.failed(VanillaGuiOverlay.HOTBAR, e);
			return;
		}
		HudOverlays.after(VanillaGuiOverlay.HOTBAR);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderCrosshair(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$crosshair(Gui hud, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.CROSSHAIR)) return;
		original.call(hud, graphics);
		HudOverlays.after(VanillaGuiOverlay.CROSSHAIR);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$bossBar(BossHealthOverlay bosses, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.BOSS_EVENT_PROGRESS)) return;
		try {
			original.call(bosses, graphics);
		} catch (RuntimeException e) {
			HudOverlays.failed(VanillaGuiOverlay.BOSS_EVENT_PROGRESS, e);
			return;
		}
		HudOverlays.after(VanillaGuiOverlay.BOSS_EVENT_PROGRESS);
	}

	/**
	 * The game draws the armor before the health bar, Forge after it. Both entries are opened here, in Forge's order, so that
	 * a bar a mod draws in place of the health bar finds the height that has not counted it; the armor is drawn outside
	 * whatever a listener did to the pose for the health bar.
	 */
	@Inject(method = "renderPlayerHealth", at = @At(value = "CONSTANT", args = "stringValue=armor"))
	private void ffml$beforeArmor(GuiGraphics graphics, CallbackInfo ci) {
		Matrix4f pose = new Matrix4f(graphics.pose().last().pose());
		ffml$onFoot = false;
		ffml$health = HudOverlays.before(VanillaGuiOverlay.PLAYER_HEALTH);
		ffml$healthUp = 0;
		if (ffml$health && (Object) this instanceof ForgeGui forge) {
			ffml$healthUp = forge.leftHeight - ffml$FIRST_ROW;
			forge.leftHeight += ffml$healthHeight();
		}
		graphics.pose().pushPose();
		graphics.pose().last().pose().set(pose);
		ffml$armor = HudOverlays.before(VanillaGuiOverlay.ARMOR_LEVEL);
		ffml$iconsUp = (Object) this instanceof ForgeGui forge ? forge.leftHeight - ffml$FIRST_ROW - ffml$healthHeight() : 0;
	}

	/** The armor, the food and the air, which the game draws here; the hearts are a method of their own. */
	@ModifyArg(method = "renderPlayerHealth", index = 2,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"))
	private int ffml$iconHeight(int y) {
		return y - ffml$iconsUp;
	}

	@Inject(method = "renderPlayerHealth", at = @At(value = "CONSTANT", args = "stringValue=health"))
	private void ffml$afterArmor(GuiGraphics graphics, CallbackInfo ci) {
		if (ffml$armor) {
			HudOverlays.after(VanillaGuiOverlay.ARMOR_LEVEL);
			if ((Object) this instanceof ForgeGui forge) forge.leftHeight += 10;
		}
		graphics.pose().popPose();
	}

	@WrapWithCondition(method = "renderPlayerHealth",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=armor"), to = @At(value = "CONSTANT", args = "stringValue=health")))
	private boolean ffml$armorIcon(GuiGraphics graphics, ResourceLocation texture, int x, int y, int u, int v, int width, int height) {
		return ffml$armor;
	}

	@WrapOperation(method = "renderPlayerHealth", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderHearts(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/entity/player/Player;IIIIFIIIZ)V"))
	private void ffml$hearts(Gui hud, GuiGraphics graphics, Player player, int left, int top, int rowHeight, int regeneration, float maximum,
			int health, int shownHealth, int absorption, boolean blinking, Operation<Void> original) {
		if (!ffml$health) return;
		HudOverlays.restore(); // the armor's listeners came in between
		graphics.pose().pushPose();
		graphics.pose().translate(0.0F, -ffml$healthUp, 0.0F);
		original.call(hud, graphics, player, left, top, rowHeight, regeneration, maximum, health, shownHealth, absorption, blinking);
		graphics.pose().popPose();
		HudOverlays.after(VanillaGuiOverlay.PLAYER_HEALTH);
	}

	@Inject(method = "renderPlayerHealth", at = @At(value = "CONSTANT", args = "stringValue=food"))
	private void ffml$beforeFood(GuiGraphics graphics, CallbackInfo ci) {
		ffml$onFoot = true;
		ffml$food = HudOverlays.before(VanillaGuiOverlay.FOOD_LEVEL);
		ffml$iconsUp = (Object) this instanceof ForgeGui forge ? forge.rightHeight - ffml$FIRST_ROW : 0;
	}

	@WrapWithCondition(method = "renderPlayerHealth",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=food"), to = @At(value = "CONSTANT", args = "stringValue=air")))
	private boolean ffml$foodIcon(GuiGraphics graphics, ResourceLocation texture, int x, int y, int u, int v, int width, int height) {
		return ffml$food;
	}

	/** Reached with a mount too, when the game draws no food. */
	@Inject(method = "renderPlayerHealth", at = @At(value = "CONSTANT", args = "stringValue=air"))
	private void ffml$beforeAir(GuiGraphics graphics, CallbackInfo ci) {
		if (ffml$food) {
			ffml$food = false;
			HudOverlays.after(VanillaGuiOverlay.FOOD_LEVEL);
			if ((Object) this instanceof ForgeGui forge) forge.rightHeight += 10;
		}
		ffml$air = HudOverlays.before(VanillaGuiOverlay.AIR_LEVEL);
		ffml$airDrawn = false;
		// the game's air is a row up for the food already, drawn or not
		ffml$iconsUp = (Object) this instanceof ForgeGui forge ? forge.rightHeight - ffml$FIRST_ROW - (ffml$onFoot ? 10 : 0) : 0;
	}

	@WrapWithCondition(method = "renderPlayerHealth",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=air")))
	private boolean ffml$airBubble(GuiGraphics graphics, ResourceLocation texture, int x, int y, int u, int v, int width, int height) {
		ffml$airDrawn = ffml$air;
		return ffml$air;
	}

	@Inject(method = "renderPlayerHealth", at = @At("TAIL"))
	private void ffml$afterAir(GuiGraphics graphics, CallbackInfo ci) {
		if (!ffml$air) return;
		HudOverlays.after(VanillaGuiOverlay.AIR_LEVEL);
		if (ffml$airDrawn && (Object) this instanceof ForgeGui forge) forge.rightHeight += 10;
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderVehicleHealth(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$mountHealth(Gui hud, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.MOUNT_HEALTH)) return;
		// The game has the air above the mount's hearts, so the air's row is not one that moves them.
		int up = (Object) this instanceof ForgeGui forge ? forge.rightHeight - ffml$FIRST_ROW - (ffml$airDrawn ? 10 : 0) : 0;
		graphics.pose().pushPose();
		graphics.pose().translate(0.0F, -up, 0.0F);
		original.call(hud, graphics);
		graphics.pose().popPose();
		Player player = Minecraft.getInstance().player;
		if (player != null && player.getVehicle() instanceof LivingEntity mount && (Object) this instanceof ForgeGui forge) {
			// a row of ten hearts each, and three rows at most
			int hearts = Math.min((int) (mount.getMaxHealth() + 0.5F) / 2, 30);
			forge.rightHeight += 10 * Mth.positiveCeilDiv(hearts, 10);
		}
		HudOverlays.after(VanillaGuiOverlay.MOUNT_HEALTH);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderJumpMeter(Lnet/minecraft/world/entity/PlayerRideableJumping;Lnet/minecraft/client/gui/GuiGraphics;I)V"))
	private void ffml$jumpBar(Gui hud, PlayerRideableJumping mount, GuiGraphics graphics, int x, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.JUMP_BAR)) return;
		original.call(hud, mount, graphics, x);
		HudOverlays.after(VanillaGuiOverlay.JUMP_BAR);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderExperienceBar(Lnet/minecraft/client/gui/GuiGraphics;I)V"))
	private void ffml$experienceBar(Gui hud, GuiGraphics graphics, int x, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.EXPERIENCE_BAR)) return;
		original.call(hud, graphics, x);
		HudOverlays.after(VanillaGuiOverlay.EXPERIENCE_BAR);
	}

	/** Above the bars, however high mods' own make them. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderSelectedItemName(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$itemName(Gui hud, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.ITEM_NAME)) return;
		graphics.pose().pushPose();
		graphics.pose().translate(0.0F, -ffml$aboveBars(), 0.0F);
		try {
			original.call(hud, graphics);
		} catch (RuntimeException e) {
			HudOverlays.failed(VanillaGuiOverlay.ITEM_NAME, e);
			return;
		} finally {
			graphics.pose().popPose();
		}
		HudOverlays.after(VanillaGuiOverlay.ITEM_NAME);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;renderTooltip(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$spectatorTooltip(SpectatorGui spectator, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.ITEM_NAME)) return;
		original.call(spectator, graphics);
		HudOverlays.after(VanillaGuiOverlay.ITEM_NAME);
	}

	@WrapOperation(method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(Lnet/minecraft/client/renderer/RenderType;IIIII)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=sleep")))
	private void ffml$sleepFade(GuiGraphics graphics, RenderType type, int left, int top, int right, int bottom, int color,
			Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.SLEEP_FADE)) return;
		original.call(graphics, type, left, top, right, bottom, color);
		HudOverlays.after(VanillaGuiOverlay.SLEEP_FADE);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;renderEffects(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$effectIcons(Gui hud, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.POTION_ICONS)) return;
		try {
			original.call(hud, graphics);
		} catch (RuntimeException e) {
			HudOverlays.failed(VanillaGuiOverlay.POTION_ICONS, e);
			return;
		}
		HudOverlays.after(VanillaGuiOverlay.POTION_ICONS);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$debugText(DebugScreenOverlay debug, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.DEBUG_TEXT)) return;
		original.call(debug, graphics);
		HudOverlays.after(VanillaGuiOverlay.DEBUG_TEXT);
	}

	@Inject(method = "render", at = @At(value = "CONSTANT", args = "stringValue=overlayMessage"))
	private void ffml$beforeActionBar(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		ffml$record = HudOverlays.before(VanillaGuiOverlay.RECORD_OVERLAY);
	}

	@ModifyArg(method = "render", index = 1,
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=overlayMessage"),
					to = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private float ffml$actionBarHeight(float y) {
		return y - ffml$aboveBars();
	}

	@WrapWithCondition(method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;drawBackdrop(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;III)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=overlayMessage"),
					to = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private boolean ffml$actionBarBackdrop(Gui hud, GuiGraphics graphics, Font font, int y, int width, int color) {
		return ffml$record;
	}

	@WrapWithCondition(method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=overlayMessage"),
					to = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private boolean ffml$actionBarText(GuiGraphics graphics, Font font, Component text, int x, int y, int color) {
		return ffml$record;
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;pop()V", ordinal = 0),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=overlayMessage")))
	private void ffml$afterActionBar(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		if (!ffml$record) return;
		ffml$record = false;
		HudOverlays.after(VanillaGuiOverlay.RECORD_OVERLAY);
	}

	@Inject(method = "render", at = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle"))
	private void ffml$beforeTitle(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		ffml$title = HudOverlays.before(VanillaGuiOverlay.TITLE_TEXT);
	}

	@WrapWithCondition(method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;drawBackdrop(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;III)V"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private boolean ffml$titleBackdrop(Gui hud, GuiGraphics graphics, Font font, int y, int width, int color) {
		return ffml$title;
	}

	@WrapWithCondition(method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private boolean ffml$titleText(GuiGraphics graphics, Font font, Component text, int x, int y, int color) {
		return ffml$title;
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;pop()V", ordinal = 0),
			slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=titleAndSubtitle")))
	private void ffml$afterTitle(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
		if (!ffml$title) return;
		ffml$title = false;
		HudOverlays.after(VanillaGuiOverlay.TITLE_TEXT);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/SubtitleOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;)V"))
	private void ffml$subtitles(SubtitleOverlay subtitles, GuiGraphics graphics, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.SUBTITLES)) return;
		original.call(subtitles, graphics);
		HudOverlays.after(VanillaGuiOverlay.SUBTITLES);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Gui;displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/scores/Objective;)V"))
	private void ffml$scoreboard(Gui hud, GuiGraphics graphics, Objective objective, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.SCOREBOARD)) return;
		original.call(hud, graphics, objective);
		HudOverlays.after(VanillaGuiOverlay.SCOREBOARD);
	}

	/** Forge's event says where the chat stands, from the bottom of the screen. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/ChatComponent;render(Lnet/minecraft/client/gui/GuiGraphics;III)V"))
	private void ffml$chat(ChatComponent chat, GuiGraphics graphics, int ticks, int mouseX, int mouseY, Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.CHAT_PANEL)) return;
		Minecraft game = Minecraft.getInstance();
		int bottom = graphics.guiHeight() - 40;
		CustomizeGuiOverlayEvent.Chat event = new CustomizeGuiOverlayEvent.Chat(game.getWindow(), graphics, game.getFrameTime(), 0, bottom);
		HudOverlays.ask(VanillaGuiOverlay.CHAT_PANEL, event);
		graphics.pose().pushPose();
		graphics.pose().translate(event.getPosX(), (event.getPosY() - bottom) / chat.getScale(), 0.0D);
		original.call(chat, graphics, ticks, mouseX, mouseY);
		graphics.pose().popPose();
		HudOverlays.after(VanillaGuiOverlay.CHAT_PANEL);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V"))
	private void ffml$playerList(PlayerTabOverlay list, GuiGraphics graphics, int width, Scoreboard scoreboard, Objective objective,
			Operation<Void> original) {
		if (!HudOverlays.before(VanillaGuiOverlay.PLAYER_LIST)) return;
		original.call(list, graphics, width, scoreboard, objective);
		HudOverlays.after(VanillaGuiOverlay.PLAYER_LIST);
	}

	/** How far what stands over the hotbar moves up, past where the game puts it, to stay over the bars. */
	@Unique
	private float ffml$aboveBars() {
		if (!((Object) this instanceof ForgeGui forge)) return 0.0F;
		return Math.max(Math.max(forge.leftHeight, forge.rightHeight) - 59, 0);
	}

	/** The health bar's height as Forge counts it: rows of twenty, closer together the more there are. */
	@Unique
	private static int ffml$healthHeight() {
		if (!(Minecraft.getInstance().getCameraEntity() instanceof Player player)) return 0;
		float maximum = Math.max(player.getMaxHealth(), Mth.ceil(player.getHealth()));
		int rows = Mth.ceil((maximum + Mth.ceil(player.getAbsorptionAmount())) / 2.0F / 10.0F);
		int rowHeight = Math.max(10 - (rows - 2), 3);
		return rows * rowHeight + (rowHeight == 10 ? 0 : 10 - rowHeight);
	}
}
