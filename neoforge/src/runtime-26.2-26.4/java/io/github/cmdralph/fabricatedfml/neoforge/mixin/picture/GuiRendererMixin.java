package io.github.cmdralph.fabricatedfml.neoforge.mixin.picture;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.gui.PictureInPictureRendererPool;
import net.neoforged.neoforge.client.gui.PictureInPictureRendererRegistration;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mods' picture-in-picture renderers, kept in NeoForge's pools so that one can draw several times a frame. The game's and
 * Fabric API's renderers stay where they are: only a state a mod registered a renderer for is taken from them.
 */
@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
	/** What mods registered. They are asked once, as a game can have several of these. */
	@Unique
	private static List<PictureInPictureRendererRegistration<?>> ffml$registered;

	@Shadow
	@Final
	private GuiRenderState renderState;
	@Shadow
	@Final
	private FeatureRenderDispatcher featureRenderDispatcher;

	/** Made at the first use, when every mod has been constructed. */
	@Unique
	private Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRendererPool<?>> ffml$pools;
	@Unique
	private final Set<PictureInPictureRenderState> ffml$drawn = new ReferenceOpenHashSet<>();

	@WrapOperation(method = "preparePictureInPicture", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;forEachPictureInPicture(Ljava/util/function/Consumer;)V"))
	private void ffml$reuseFirst(GuiRenderState states, Consumer<PictureInPictureRenderState> each, Operation<Void> original, @Local int guiScale) {
		if (ffml$pools == null) {
			if (ffml$registered == null) ffml$registered = ClientHooks.gatherPictureInPictureRenderers(List.of());
			ffml$pools = PictureInPictureRendererPool.createPools(ffml$registered);
		}
		// As NeoForge does: a state gets back the renderer that drew it before, ahead of any that would take one over.
		if (!ffml$pools.isEmpty()) {
			states.forEachPictureInPicture(state -> {
				if (ffml$draw(state, guiScale, true)) ffml$drawn.add(state);
			});
		}
		original.call(states, each);
		ffml$drawn.clear();
	}

	@WrapMethod(method = "preparePictureInPictureState(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;I)V")
	private void ffml$modded(PictureInPictureRenderState state, int guiScale, Operation<Void> original) {
		if (!ffml$pools.containsKey(state.getClass())) {
			original.call(state, guiScale);
		} else if (ffml$drawn.add(state)) {
			ffml$draw(state, guiScale, false);
		}
	}

	@Unique
	@SuppressWarnings("unchecked")
	private <T extends PictureInPictureRenderState> boolean ffml$draw(T state, int guiScale, boolean reuseOnly) {
		PictureInPictureRendererPool<T> pool = (PictureInPictureRendererPool<T>) ffml$pools.get(state.getClass());
		if (pool == null) return false;
		PictureInPictureRenderer<T> renderer = pool.get(state, guiScale, reuseOnly);
		if (renderer == null) return false;
		renderer.prepare(state, renderState, featureRenderDispatcher, guiScale);
		return true;
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void ffml$recycle(CallbackInfo info) {
		if (ffml$pools != null && !ffml$pools.isEmpty()) ffml$pools.values().forEach(PictureInPictureRendererPool::clearUnusedRenderers);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void ffml$close(CallbackInfo info) {
		if (ffml$pools != null) ffml$pools.values().forEach(PictureInPictureRendererPool::close);
	}
}
