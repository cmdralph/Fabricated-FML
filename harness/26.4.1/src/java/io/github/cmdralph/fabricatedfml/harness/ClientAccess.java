package io.github.cmdralph.fabricatedfml.harness;

import java.io.IOException;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** Where 26.4.1 keeps what the harness needs. */
final class ClientAccess {
	private ClientAccess() {
	}

	static Screen screen(Minecraft minecraft) {
		return minecraft.gui.screen();
	}

	/** Whether the loading screen still covers everything. */
	static boolean loading(Minecraft minecraft) {
		return minecraft.gui.overlay() != null;
	}

	/** Saves a file in screenshots/ in the game directory. */
	static void screenshot(Minecraft minecraft, String file, Consumer<Component> done) {
		Screenshot.grab(minecraft.gameDirectory, file, minecraft.gameRenderer.mainRenderTarget(), 1, done);
	}

	static void press(AbstractButton button) {
		button.onPress(new KeyEvent(0, 0, 0, false));
	}

	/** Shows the screen that edits a world. */
	static void edit(Minecraft minecraft, String world) throws IOException {
		minecraft.setScreenAndShow(EditWorldScreen.create(minecraft, minecraft.getLevelSource().createAccess(world), changed -> minecraft.stop()));
	}
}
