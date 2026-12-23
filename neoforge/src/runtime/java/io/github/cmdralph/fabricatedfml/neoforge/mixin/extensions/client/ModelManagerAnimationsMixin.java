package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import io.github.cmdralph.fabricatedfml.neoforge.ModelAnimations;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModelManager.class)
abstract class ModelManagerAnimationsMixin {
	@Inject(method = "reload", at = @At("HEAD"))
	private void fabricatedFml$animations(PreparableReloadListener.SharedState state, Executor prepare,
			PreparableReloadListener.PreparationBarrier barrier, Executor apply, CallbackInfoReturnable<CompletableFuture<Void>> info) {
		ModelAnimations.reloading(state);
	}
}
