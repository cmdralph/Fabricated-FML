package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RegisterItemDecorationsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * A mod's listeners of the HUD, and its code that draws parts of it, that fail, or leave the drawing set up otherwise than
 * they found it.
 */
public final class HudListenersCheck {
	private enum Failure {
		BEFORE, AFTER, CHAT, DEBUG_TEXT, BOSS_BAR, EFFECT_ICON, ITEM_NAME, ITEM_DECORATOR
	}

	/** The parts in which something fails, which all have to be drawn again afterwards. */
	private static final List<VanillaGuiOverlay> FAILING = List.of(VanillaGuiOverlay.HOTBAR, VanillaGuiOverlay.CHAT_PANEL,
			VanillaGuiOverlay.DEBUG_TEXT, VanillaGuiOverlay.BOSS_EVENT_PROGRESS, VanillaGuiOverlay.POTION_ICONS,
			VanillaGuiOverlay.ITEM_NAME);

	private static final int EFFECT_TICKS = 200; // longer than the step
	private static final Set<Failure> TO_FAIL = EnumSet.noneOf(Failure.class);
	private static final Set<ResourceLocation> FRAME = new HashSet<>();
	private static Set<ResourceLocation> last = Set.of();
	private static int frames; // since the last failure
	private static boolean changing;
	private static float @Nullable [] color;
	private static boolean blending;
	private static boolean debug;
	private static @Nullable ServerBossEvent boss;
	private static ItemStack held = ItemStack.EMPTY;

	private HudListenersCheck() {
	}

	/** Told by a mixin as the crosshair is drawn. */
	public static void crosshair() {
		if (!changing) return;
		color = RenderSystem.getShaderColor().clone();
		blending = GL11.glIsEnabled(GL11.GL_BLEND);
	}

	/** The test item's font for its name over the hotbar, which fails as it is asked for. */
	static IClientItemExtensions nameFont() {
		return new IClientItemExtensions() {
			@Override
			public @Nullable Font getFont(ItemStack stack, FontContext context) {
				if (context == FontContext.SELECTED_ITEM_NAME) fail(Failure.ITEM_NAME);
				return null;
			}
		};
	}

	/** The test effect's icon, which fails as it is drawn. */
	static IClientMobEffectExtensions icon() {
		return new IClientMobEffectExtensions() {
			@Override
			public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics graphics, int x, int y, float z, float alpha) {
				fail(Failure.EFFECT_ICON);
				return true;
			}
		};
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterItemDecorationsEvent.class,
				event -> event.register(Content.STICKY.get(), (graphics, font, stack, x, y) -> {
					fail(Failure.ITEM_DECORATOR);
					return false;
				}));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, CustomizeGuiOverlayEvent.BossEventProgress.class,
				event -> fail(Failure.BOSS_BAR));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiOverlayEvent.Pre.class, event -> {
			if (event.getOverlay() == VanillaGuiOverlay.HOTBAR.type()) fail(Failure.BEFORE);
			if (changing && event.getOverlay() == VanillaGuiOverlay.CROSSHAIR.type()) RenderSystem.disableBlend();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiOverlayEvent.Post.class, event -> {
			FRAME.add(event.getOverlay().id());
			if (event.getOverlay() == VanillaGuiOverlay.HOTBAR.type()) {
				if (changing) RenderSystem.setShaderColor(1, 0, 0, 0.5F);
				fail(Failure.AFTER);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, CustomizeGuiOverlayEvent.Chat.class,
				event -> fail(Failure.CHAT));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, CustomizeGuiOverlayEvent.DebugText.class,
				event -> fail(Failure.DEBUG_TEXT));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Pre.class, event -> FRAME.clear());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Post.class, event -> {
			last = Set.copyOf(FRAME);
			frames++;
		});
		ClientChecks.step("overlayfail", HudListenersCheck::failing);
		ClientChecks.step("overlaystate", HudListenersCheck::state);
	}

	/** Once each, so that the game's log holds one of each. */
	private static void fail(Failure failure) {
		if (!TO_FAIL.remove(failure)) return;
		frames = 0;
		throw new IllegalStateException("a listener of the test mod fails on purpose: " + failure);
	}

	private static boolean failing(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			debug = minecraft.options.renderDebug;
			minecraft.options.renderDebug = true;
			show(minecraft);
			TO_FAIL.addAll(EnumSet.allOf(Failure.class));
			return false;
		}
		if ((!TO_FAIL.isEmpty() || frames < 2) && tick < 100) return false;
		minecraft.options.renderDebug = debug;
		hide(minecraft);
		String problem = !TO_FAIL.isEmpty() ? "these were never asked: " + TO_FAIL
				: FAILING.stream().allMatch(part -> last.contains(part.id())) ? null : "after the failures a frame had only " + last;
		TO_FAIL.clear();
		Checks.report("overlayfail", level, problem);
		return true;
	}

	/** What the HUD draws only when there is something to draw: a boss's bar, an effect's icon and the held item. */
	private static void show(Minecraft minecraft) {
		boss = new ServerBossEvent(Component.literal("ffmltest"), BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS);
		minecraft.gui.getBossOverlay().update(ClientboundBossEventPacket.createAddPacket(boss));
		minecraft.player.addEffect(new MobEffectInstance(Content.GLUM.get(), EFFECT_TICKS));
		Inventory inventory = minecraft.player.getInventory();
		held = inventory.getItem(inventory.selected);
		inventory.setItem(inventory.selected, new ItemStack(Content.STICKY.get()));
	}

	private static void hide(Minecraft minecraft) {
		if (boss != null) minecraft.gui.getBossOverlay().update(ClientboundBossEventPacket.createRemovePacket(boss.getId()));
		boss = null;
		minecraft.player.removeEffect(Content.GLUM.get());
		Inventory inventory = minecraft.player.getInventory();
		inventory.setItem(inventory.selected, held);
		held = ItemStack.EMPTY;
	}

	private static boolean state(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			changing = true;
			color = null;
			return false;
		}
		if (color == null && tick < 100) return false;
		changing = false;
		Checks.report("overlaystate", level, color == null ? "the crosshair was never drawn"
				: Arrays.equals(color, new float[] { 1, 1, 1, 1 }) && blending ? null
						: "after listeners changed them, the crosshair was drawn in " + Arrays.toString(color) + ", blending " + blending);
		return true;
	}
}
