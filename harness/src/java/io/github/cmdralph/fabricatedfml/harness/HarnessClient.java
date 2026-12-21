package io.github.cmdralph.fabricatedfml.harness;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Logs each screen a client shows, and once it has been in a world for a while takes a screenshot and quits. */
public final class HarnessClient {
	private static final Logger LOGGER = LoggerFactory.getLogger("ffml-harness");
	private static final int SCREENSHOT_TICK = Integer.getInteger("ffml.harness.ticks", 200);
	private static final int STOP_TICK = SCREENSHOT_TICK + 40;

	private static String screen = "";
	private static int ticksInWorld;

	private HarnessClient() {
	}

	public static void tick(Minecraft minecraft) {
		Screen shown = ClientAccess.screen(minecraft);
		String name = shown == null ? "none" : shown.getClass().getName();
		if (!name.equals(screen)) {
			screen = name;
			LOGGER.info("HARNESS screen {}{}", name, shown == null ? "" : " \"" + shown.getTitle().getString() + "\"");
		}
		if (minecraft.level == null || minecraft.player == null) {
			return;
		}
		ticksInWorld++;
		if (ticksInWorld == 1) {
			LOGGER.info("HARNESS joined a world as {}", minecraft.player.getName().getString());
		} else if (ticksInWorld == SCREENSHOT_TICK) {
			ClientAccess.screenshot(minecraft, message -> LOGGER.info("HARNESS screenshot: {}", message.getString()));
		} else if (ticksInWorld == STOP_TICK) {
			LOGGER.info("HARNESS done after {} ticks in the world", ticksInWorld);
			minecraft.stop();
		}
	}
}
