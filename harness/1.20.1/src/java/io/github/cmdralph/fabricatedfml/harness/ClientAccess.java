package io.github.cmdralph.fabricatedfml.harness;

import java.io.IOException;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.network.chat.Component;

/** Where 1.20.1 keeps what the harness needs. */
final class ClientAccess {
	private ClientAccess() {
	}

	static Screen screen(Minecraft minecraft) {
		return minecraft.screen;
	}

	/** Whether the loading screen still covers everything. */
	static boolean loading(Minecraft minecraft) {
		return minecraft.getOverlay() != null;
	}

	/** Saves a file in screenshots/ in the game directory. */
	static void screenshot(Minecraft minecraft, String file, Consumer<Component> done) {
		Screenshot.grab(minecraft.gameDirectory, file, minecraft.getMainRenderTarget(), done);
	}

	static void press(AbstractButton button) {
		button.onPress();
	}

	/** Shows the screen that edits a world. */
	static void edit(Minecraft minecraft, String world) throws IOException {
		minecraft.setScreen(new EditWorldScreen(changed -> minecraft.stop(), minecraft.getLevelSource().createAccess(world)));
	}
}
