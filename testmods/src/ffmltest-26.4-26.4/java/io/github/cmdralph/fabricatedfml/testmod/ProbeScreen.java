package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** An empty screen that counts how often it is drawn, and leaves the game running. */
final class ProbeScreen extends Screen {
	int drawn;

	ProbeScreen(String name) {
		super(Component.literal(name));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		drawn++;
		super.extractRenderState(graphics);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
