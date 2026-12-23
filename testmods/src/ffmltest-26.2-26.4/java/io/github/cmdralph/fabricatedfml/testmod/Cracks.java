package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/** Has the game get the cracks on blocks ready. From 26.2 on it asks the models as it submits them. */
final class Cracks {
	private Cracks() {
	}

	static void submit(LevelRenderState render) throws ReflectiveOperationException {
		Object collector = Proxy.newProxyInstance(Cracks.class.getClassLoader(), new Class<?>[] {SubmitNodeCollector.class},
				(proxy, method, arguments) -> null);
		Method submit = LevelRenderer.class.getDeclaredMethod("submitBlockDestroyAnimation", PoseStack.class,
				SubmitNodeCollector.class, LevelRenderState.class);
		submit.setAccessible(true);
		submit.invoke(Minecraft.getInstance().levelRenderer, new PoseStack(), collector, render);
	}
}
