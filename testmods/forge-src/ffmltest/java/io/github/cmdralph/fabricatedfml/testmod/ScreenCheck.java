package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/**
 * What a mod hears of screens and may do to them: one screen of the mod's with a second layered over it, a button added
 * to the first, whose drawing is cancelled, and a third whose opening is cancelled.
 */
final class ScreenCheck {
	/** A screen that counts how often it is drawn and leaves the game running. */
	private static final class Counted extends Screen {
		private int drawn;

		private Counted(String name) {
			super(Component.literal(name));
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			drawn++;
			renderBackground(graphics);
			super.render(graphics, mouseX, mouseY, partialTick);
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}

	/** What was posted of the two screens' drawing, in order, and what else was posted. */
	private static final List<String> DRAWING = new ArrayList<>();
	private static final Set<String> HEARD = new HashSet<>();
	private static @Nullable Counted under;
	private static @Nullable Counted over;
	private static @Nullable Counted refused;
	private static @Nullable Button added;
	private static int framesAtStart;

	private ScreenCheck() {
	}

	static void register() {
		listen();
		ClientChecks.step("screen", (minecraft, level, tick) -> {
			if (tick == 0) {
				open(minecraft);
				return false;
			}
			if (ClientChecks.frames() - framesAtStart < 2) return false;
			Checks.run("screen", level, () -> judge(minecraft));
			return true;
		});
	}

	private static void listen() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Opening.class, event -> {
			if (refused != null && event.getNewScreen() == refused) event.setCanceled(true);
			else note("opening", event.getNewScreen());
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Closing.class,
				event -> note("closing", event.getScreen()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Init.Pre.class,
				event -> note("preparing", event.getScreen()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Init.Post.class, event -> {
			note("prepared", event.getScreen());
			if (under != null && event.getScreen() == under) {
				added = Button.builder(Component.literal("added"), button -> { }).bounds(0, 0, 50, 20).build();
				event.addListener(added);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.BackgroundRendered.class,
				event -> note("background", event.getScreen()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Render.Pre.class, event -> {
			if (under != null && event.getScreen() == under) {
				DRAWING.add("before under");
				event.setCanceled(true);
			} else if (over != null && event.getScreen() == over) {
				DRAWING.add("before over");
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Render.Post.class, event -> {
			if (under != null && event.getScreen() == under) DRAWING.add("after under");
			else if (over != null && event.getScreen() == over) DRAWING.add("after over");
		});
	}

	private static void note(String what, Screen screen) {
		if (under != null && screen == under) HEARD.add(what + " under");
		else if (over != null && screen == over) HEARD.add(what + " over");
	}

	private static void open(Minecraft minecraft) {
		refused = new Counted("refused");
		minecraft.setScreen(refused);
		if (minecraft.screen == null) HEARD.add("refused");
		under = new Counted("under");
		over = new Counted("over");
		minecraft.setScreen(under);
		minecraft.pushGuiLayer(over);
		framesAtStart = ClientChecks.frames();
	}

	private static @Nullable String judge(Minecraft minecraft) {
		int drawnUnder = under.drawn;
		int drawnOver = over.drawn;
		boolean button = added != null && under.children().contains(added);
		minecraft.popGuiLayer();
		boolean back = minecraft.screen == under;
		minecraft.setScreen(null);
		List<String> frame = List.of("before under", "after under", "before over", "after over");
		if (!HEARD.contains("refused")) return "a screen opened though its opening was cancelled";
		if (!HEARD.containsAll(List.of("opening under", "preparing under", "prepared under", "prepared over",
				"background over", "closing under"))) {
			return "of the screens the mod only heard " + HEARD;
		}
		if (!button) return "the button added to a screen is not among its parts";
		if (DRAWING.size() < frame.size() || !DRAWING.subList(0, frame.size()).equals(frame)) {
			return "around the two screens was posted " + DRAWING.subList(0, Math.min(8, DRAWING.size()));
		}
		if (drawnUnder != 0 || drawnOver == 0) {
			return "the screen under, whose drawing was cancelled, was drawn " + drawnUnder + " times and the one over it "
					+ drawnOver;
		}
		return back ? null : "taking the upper layer away did not leave the screen under it";
	}
}
