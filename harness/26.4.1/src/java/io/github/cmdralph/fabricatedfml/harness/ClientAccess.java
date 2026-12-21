package io.github.cmdralph.fabricatedfml.harness;

import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Where 26.4.1 keeps what the harness needs. */
final class ClientAccess {
	private ClientAccess() {
	}

	static Screen screen(Minecraft minecraft) {
		return minecraft.gui.screen();
	}

	/** Saves screenshots/harness.png in the game directory. */
	static void screenshot(Minecraft minecraft, Consumer<Component> done) {
		Screenshot.grab(minecraft.gameDirectory, "harness.png", minecraft.gameRenderer.mainRenderTarget(), 1, done);
	}
}
