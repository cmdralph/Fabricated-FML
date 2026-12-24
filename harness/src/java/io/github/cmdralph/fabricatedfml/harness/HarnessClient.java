package io.github.cmdralph.fabricatedfml.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs each screen a client shows, and once it has been in a world for a while takes a screenshot and quits. Asked about
 * missing mods, it cancels in the first launch of a game folder, then tries to optimize the world and cancels again; in
 * later launches it opens the world.
 */
public final class HarnessClient {
	private static final Logger LOGGER = LoggerFactory.getLogger("ffml-harness");
	private static final int SCREENSHOT_TICK = Integer.getInteger("ffml.harness.ticks", 200);
	private static final int STOP_TICK = SCREENSHOT_TICK + 40;

	private static String screen = "";
	private static int ticksInWorld;
	/** The latest time seen in the world. */
	private static long time = Long.MIN_VALUE;
	/** Where the player joined: a visit to another dimension doesn't count, however long its loading takes. */
	private static Object home;
	private static int ticksAsked;
	private static boolean cancelled;
	private static boolean opened;
	private static boolean edited;

	private HarnessClient() {
	}

	public static void tick(Minecraft minecraft) {
		Screen shown = ClientAccess.screen(minecraft);
		String name = shown == null ? "none" : shown.getClass().getName();
		boolean changed = !name.equals(screen);
		if (changed) {
			screen = name;
			ticksAsked = 0;
			LOGGER.info("HARNESS screen {}{}", name, shown == null ? "" : " \"" + shown.getTitle().getString() + "\"");
		}
		if (name.endsWith("MissingModsScreen") && !ClientAccess.loading(minecraft)) {
			answer(minecraft, shown);
		} else if (opened && name.endsWith("DetailedBackupConfirmScreen")) {
			// Fabric API's own warning, from 26.3 on: it names the blocks and items that are gone.
			opened = false;
			press(shown, Component.translatable("selectWorld.backupJoinSkipButton"));
		} else if (cancelled && shown instanceof TitleScreen && !edited) {
			LOGGER.info("HARNESS back at the title screen");
			edited = true;
			try {
				ClientAccess.edit(minecraft, "world");
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			press(ClientAccess.screen(minecraft), Component.translatable("selectWorld.edit.optimize"));
		} else if (changed && edited && shown instanceof EditWorldScreen) {
			LOGGER.info("HARNESS back at the edit screen");
			minecraft.stop();
		}
		if (minecraft.level == null || minecraft.player == null) {
			return;
		}
		if (home == null) home = minecraft.level.dimension();
		if (minecraft.level.dimension() != home) {
			return;
		}
		// The checks run on the server's ticks. One that is behind sets the client's clock back, and until it has caught
		// up nothing is counted. A paused game has no ticks to wait for.
		long now = minecraft.level.getGameTime();
		if (now <= time && !minecraft.isPaused()) {
			return;
		}
		time = Math.max(time, now);
		ticksInWorld++;
		if (ticksInWorld == 1) {
			LOGGER.info("HARNESS joined a world as {}", minecraft.player.getName().getString());
		} else if (ticksInWorld == SCREENSHOT_TICK) {
			ClientAccess.screenshot(minecraft, "harness.png", message -> LOGGER.info("HARNESS screenshot: {}", message.getString()));
		} else if (ticksInWorld == STOP_TICK) {
			LOGGER.info("HARNESS done after {} ticks in the world", ticksInWorld);
			minecraft.stop();
		}
	}

	/** Long enough after the screen came up for a screenshot to show it. */
	private static void answer(Minecraft minecraft, Screen asking) {
		ticksAsked++;
		if (ticksAsked == 20) {
			ClientAccess.screenshot(minecraft, "warning.png", message -> LOGGER.info("HARNESS screenshot: {}", message.getString()));
		} else if (ticksAsked == 40) {
			Path asked = minecraft.gameDirectory.toPath().resolve("harness-asked");
			try {
				if (!Files.exists(asked)) {
					Files.createFile(asked);
					cancelled = true;
				}
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			opened = !cancelled;
			press(asking, Component.translatable(cancelled ? "gui.cancel" : "fabricated-fml.guard.open"));
		}
	}

	private static void press(Screen screen, Component label) {
		LOGGER.info("HARNESS presses \"{}\"", label.getString());
		for (GuiEventListener child : screen.children()) {
			if (child instanceof AbstractButton button && button.getMessage().getString().equals(label.getString())) {
				ClientAccess.press(button);
				return;
			}
		}
		throw new IllegalStateException("No button " + label.getString());
	}
}
