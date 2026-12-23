package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.ModelAnimations;
import net.minecraft.client.renderer.block.LoadedBlockModels;
import net.neoforged.neoforge.client.entity.animation.json.AnimationLoader;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game bakes block models without animations: its method passes none on to NeoForge's. */
@Mixin(LoadedBlockModels.class)
abstract class LoadedBlockModelsMixin {
	@ModifyExpressionValue(method = "bake(Ljava/util/function/Function;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
			at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
					target = "Lnet/neoforged/neoforge/client/entity/animation/json/AnimationLoader$PendingAnimations;EMPTY:Lnet/neoforged/neoforge/client/entity/animation/json/AnimationLoader$PendingAnimations;"))
	private AnimationLoader.PendingAnimations fabricatedFml$animations(AnimationLoader.PendingAnimations none) {
		return ModelAnimations.pending();
	}
}
