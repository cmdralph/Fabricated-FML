package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's event that lets a mod change the baked models, before the game puts them to use. On this version the
 * method that posts it stays the game's.
 */
@Mixin(ModelManager.class)
abstract class ModelManagerBakingMixin {
	@WrapOperation(method = "loadModels", at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;thenCombine(Ljava/util/concurrent/CompletionStage;Ljava/util/function/BiFunction;)Ljava/util/concurrent/CompletableFuture;"))
	private static <U, V> CompletableFuture<V> fabricatedFml$modify(CompletableFuture<ModelBakery.BakingResult> baked,
			CompletionStage<U> models, BiFunction<ModelBakery.BakingResult, U, V> combine, Operation<CompletableFuture<V>> original,
			@Local(argsOnly = true, ordinal = 0) SpriteLoader.Preparations blockAtlas, @Local(argsOnly = true) ModelBakery bakery) {
		BiFunction<ModelBakery.BakingResult, U, V> posting = (result, other) -> {
			ClientHooks.onModifyBakingResult(result, blockAtlas, bakery);
			return combine.apply(result, other);
		};
		return original.call(baked, models, posting);
	}
}
