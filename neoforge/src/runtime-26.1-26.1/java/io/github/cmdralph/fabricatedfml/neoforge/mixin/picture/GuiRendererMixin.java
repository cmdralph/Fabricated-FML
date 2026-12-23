package io.github.cmdralph.fabricatedfml.neoforge.mixin.picture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.GuiBannerResultRenderer;
import net.minecraft.client.gui.render.pip.GuiBookModelRenderer;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.gui.render.pip.GuiProfilerChartRenderer;
import net.minecraft.client.gui.render.pip.GuiSignRenderer;
import net.minecraft.client.gui.render.pip.GuiSkinRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiBannerResultRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiBookModelRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiProfilerChartRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiSignRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiSkinRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.gui.PictureInPictureRendererPool;
import net.neoforged.neoforge.client.gui.PictureInPictureRendererRegistration;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mods' picture-in-picture renderers, kept in NeoForge's pools so that one can draw several times a frame. The game's and
 * Fabric API's renderers stay where they are and come first. NeoForge's pools hold the game's too, which draw only in a
 * renderer that a mod makes from them.
 */
@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
	/** The game's and what mods registered. They are asked once, as a game can have several of these. */
	@Unique
	private static List<PictureInPictureRendererRegistration<?>> ffml$registered;

	@Shadow
	@Final
	private GuiRenderState renderState;
	@Shadow
	@Final
	private Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRenderer<?>> pictureInPictureRenderers;
	@Shadow
	@Final
	private MultiBufferSource.BufferSource bufferSource;

	/** NeoForge's field. Filled at the first use, when every mod has been constructed. */
	private Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRendererPool<?>> pictureInPictureRendererPools = new HashMap<>();
	@Unique
	private boolean ffml$filled;
	@Unique
	private final Set<PictureInPictureRenderState> ffml$drawn = new ReferenceOpenHashSet<>();

	/** What NeoForge's constructor takes: a mod that makes a renderer itself hands it registrations. */
	@ModifyVariable(method = "<init>", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableMap;builder()Lcom/google/common/collect/ImmutableMap$Builder;"), argsOnly = true)
	private List<?> ffml$takeRegistrations(List<?> renderers) {
		List<PictureInPictureRendererRegistration<?>> registrations = new ArrayList<>();
		List<Object> others = new ArrayList<>();
		for (Object one : renderers) {
			if (one instanceof PictureInPictureRendererRegistration<?> registration) registrations.add(registration);
			else others.add(one);
		}
		if (registrations.isEmpty()) return renderers;
		ffml$fill(registrations);
		return others;
	}

	@Unique
	private void ffml$fill(List<PictureInPictureRendererRegistration<?>> registrations) {
		pictureInPictureRendererPools.putAll(PictureInPictureRendererPool.createPools(bufferSource, registrations));
		ffml$filled = true;
	}

	@Unique
	private static List<PictureInPictureRendererRegistration<?>> ffml$ofTheGame() {
		Minecraft minecraft = Minecraft.getInstance();
		AtlasManager atlases = minecraft.getAtlasManager();
		return List.of(new PictureInPictureRendererRegistration<>(GuiEntityRenderState.class, buffers -> new GuiEntityRenderer(buffers, minecraft.getEntityRenderDispatcher())),
				new PictureInPictureRendererRegistration<>(GuiSkinRenderState.class, GuiSkinRenderer::new),
				new PictureInPictureRendererRegistration<>(GuiBookModelRenderState.class, GuiBookModelRenderer::new),
				new PictureInPictureRendererRegistration<>(GuiBannerResultRenderState.class, buffers -> new GuiBannerResultRenderer(buffers, atlases)),
				new PictureInPictureRendererRegistration<>(GuiSignRenderState.class, buffers -> new GuiSignRenderer(buffers, atlases)),
				new PictureInPictureRendererRegistration<>(GuiProfilerChartRenderState.class, GuiProfilerChartRenderer::new));
	}

	@WrapOperation(method = "preparePictureInPicture", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;forEachPictureInPicture(Ljava/util/function/Consumer;)V"))
	private void ffml$reuseFirst(GuiRenderState states, Consumer<PictureInPictureRenderState> each, Operation<Void> original, @Local int guiScale) {
		if (!ffml$filled) {
			if (ffml$registered == null) ffml$registered = ClientHooks.gatherPictureInPictureRenderers(ffml$ofTheGame());
			ffml$fill(ffml$registered);
		}
		// As NeoForge does: a state gets back the renderer that drew it before, ahead of any that would take one over.
		states.forEachPictureInPicture(state -> {
			if (ffml$draw(state, guiScale, true)) ffml$drawn.add(state);
		});
		original.call(states, each);
		ffml$drawn.clear();
	}

	@WrapMethod(method = "preparePictureInPictureState(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;I)V")
	private void ffml$modded(PictureInPictureRenderState state, int guiScale, Operation<Void> original) {
		if (pictureInPictureRenderers.containsKey(state.getClass()) || !pictureInPictureRendererPools.containsKey(state.getClass())) {
			original.call(state, guiScale);
		} else if (ffml$drawn.add(state)) {
			ffml$draw(state, guiScale, false);
		}
	}

	@Unique
	@SuppressWarnings("unchecked")
	private <T extends PictureInPictureRenderState> boolean ffml$draw(T state, int guiScale, boolean reuseOnly) {
		PictureInPictureRendererPool<T> pool = (PictureInPictureRendererPool<T>) pictureInPictureRendererPools.get(state.getClass());
		if (pool == null) return false;
		PictureInPictureRenderer<T> renderer = pool.get(state, guiScale, reuseOnly);
		if (renderer == null) return false;
		renderer.prepare(state, renderState, guiScale);
		return true;
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void ffml$recycle(CallbackInfo info) {
		pictureInPictureRendererPools.values().forEach(PictureInPictureRendererPool::clearUnusedRenderers);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void ffml$close(CallbackInfo info) {
		pictureInPictureRendererPools.values().forEach(PictureInPictureRendererPool::close);
	}
}
