package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/** A mod's listeners of the HUD that fail, or leave the drawing set up otherwise than they found it. */
public final class HudListenersCheck {
	private enum Failure {
		BEFORE, AFTER, CHAT, DEBUG_TEXT
	}

	private static final Set<Failure> TO_FAIL = EnumSet.noneOf(Failure.class);
	private static final Set<ResourceLocation> FRAME = new HashSet<>();
	private static Set<ResourceLocation> last = Set.of();
	private static int frames; // since the last failure
	private static boolean changing;
	private static float @Nullable [] color;
	private static boolean blending;
	private static boolean debug;

	private HudListenersCheck() {
	}

	/** Told by a mixin as the crosshair is drawn. */
	public static void crosshair() {
		if (!changing) return;
		color = RenderSystem.getShaderColor().clone();
		blending = GL11.glIsEnabled(GL11.GL_BLEND);
	}

	static void register() {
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
			TO_FAIL.addAll(EnumSet.allOf(Failure.class));
			return false;
		}
		if ((!TO_FAIL.isEmpty() || frames < 2) && tick < 100) return false;
		minecraft.options.renderDebug = debug;
		String problem = !TO_FAIL.isEmpty() ? "these were never asked: " + TO_FAIL
				: last.contains(VanillaGuiOverlay.HOTBAR.id()) && last.contains(VanillaGuiOverlay.CHAT_PANEL.id())
						&& last.contains(VanillaGuiOverlay.DEBUG_TEXT.id()) ? null : "after the failures a frame had only " + last;
		TO_FAIL.clear();
		Checks.report("overlayfail", level, problem);
		return true;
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
