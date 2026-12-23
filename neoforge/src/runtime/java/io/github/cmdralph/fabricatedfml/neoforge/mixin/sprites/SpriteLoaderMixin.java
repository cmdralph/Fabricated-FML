package io.github.cmdralph.fabricatedfml.neoforge.mixin.sprites;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.SpriteMetadata;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SpriteLoader.class)
abstract class SpriteLoaderMixin {
	@WrapOperation(method = "loadAndStitch", at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Object> fabricatedFml$withMetadata(Supplier<Object> listing, Executor executor,
			Operation<CompletableFuture<Object>> original, @Local(argsOnly = true) Set<MetadataSectionType<?>> additional) {
		return original.call(SpriteMetadata.around(additional, listing), executor);
	}
}
