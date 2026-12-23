package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.Method;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.BlockFeatureRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/** Has the game get the cracks on blocks ready. In 26.1 it submits the models, and asks them as it fills the buffer. */
final class Cracks {
	private Cracks() {
	}

	static void submit(LevelRenderState render) throws ReflectiveOperationException {
		SubmitNodeStorage storage = new SubmitNodeStorage();
		Method submit = LevelRenderer.class.getDeclaredMethod("submitBlockDestroyAnimation", PoseStack.class,
				SubmitNodeCollector.class, LevelRenderState.class);
		submit.setAccessible(true);
		submit.invoke(Minecraft.getInstance().levelRenderer, new PoseStack(), storage, render);
		Method fill = BlockFeatureRenderer.class.getDeclaredMethod("renderBreakingBlockModelSubmits", SubmitNodeCollection.class,
				MultiBufferSource.BufferSource.class);
		fill.setAccessible(true);
		// The buffer is thrown away, so nothing is drawn.
		try (ByteBufferBuilder buffer = new ByteBufferBuilder(1 << 16)) {
			fill.invoke(new BlockFeatureRenderer(), storage.order(0), MultiBufferSource.immediate(buffer));
		}
	}
}
