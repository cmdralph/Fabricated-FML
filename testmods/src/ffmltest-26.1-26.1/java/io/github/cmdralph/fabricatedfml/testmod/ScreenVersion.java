package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;
import net.neoforged.neoforge.client.gui.PictureInPictureRendererRegistration;

/** What the screen checks do in a way of their own on 26.1: screens are layered, and a renderer is written. */
final class ScreenVersion {
	private ScreenVersion() {
	}

	static boolean isClear(Minecraft minecraft) {
		return minecraft.screen == null;
	}

	static void open(Minecraft minecraft, Screen under, Screen over) {
		minecraft.setScreen(under);
		minecraft.pushGuiLayer(over);
	}

	static void close(Minecraft minecraft) {
		minecraft.popGuiLayer();
		minecraft.setScreen(null);
	}

	static void registerRenderer(IEventBus modBus) {
		modBus.addListener(RegisterPictureInPictureRenderersEvent.class,
				event -> event.register(ScreenCheck.PipState.class, Renderer::new));
	}

	/** A renderer as a mod makes one, for this mod's pictures alone. */
	static GuiRenderer renderer(Minecraft minecraft) {
		return new GuiRenderer(new GuiRenderState(), minecraft.renderBuffers().bufferSource(), minecraft.gameRenderer.getSubmitNodeStorage(),
				minecraft.gameRenderer.getFeatureRenderDispatcher(), List.of(new PictureInPictureRendererRegistration<>(ScreenCheck.PipState.class, Renderer::new)));
	}

	private static final class Renderer extends PictureInPictureRenderer<ScreenCheck.PipState> {
		private Renderer(MultiBufferSource.BufferSource buffers) {
			super(buffers);
		}

		@Override
		public Class<ScreenCheck.PipState> getRenderStateClass() {
			return ScreenCheck.PipState.class;
		}

		@Override
		protected void renderToTexture(ScreenCheck.PipState state, PoseStack pose) {
			ScreenCheck.drawn(this, state);
		}

		@Override
		protected String getTextureLabel() {
			return "ffmltest picture";
		}

		@Override
		public void close() {
			ScreenCheck.closed(this);
			super.close();
		}
	}
}
