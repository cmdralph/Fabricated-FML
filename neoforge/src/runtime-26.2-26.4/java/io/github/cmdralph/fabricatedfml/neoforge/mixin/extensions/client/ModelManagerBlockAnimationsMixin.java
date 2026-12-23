package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.ModelAnimations;
import net.minecraft.client.resources.model.ModelManager;
import net.neoforged.neoforge.client.entity.animation.json.AnimationLoader;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game's reload hands no animations on for the block models: its method passes none to NeoForge's. */
@Mixin(ModelManager.class)
abstract class ModelManagerBlockAnimationsMixin {
	@ModifyExpressionValue(method = "loadModels(Lnet/minecraft/client/renderer/texture/SpriteLoader$Preparations;Lnet/minecraft/client/renderer/texture/SpriteLoader$Preparations;"
			+ "Lnet/minecraft/client/resources/model/ModelBakery;Lnet/minecraft/client/renderer/block/LoadedBlockModels;Lit/unimi/dsi/fastutil/objects/Object2IntMap;"
			+ "Lnet/minecraft/client/model/geom/EntityModelSet;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
			at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
					target = "Lnet/neoforged/neoforge/client/entity/animation/json/AnimationLoader$PendingAnimations;EMPTY:Lnet/neoforged/neoforge/client/entity/animation/json/AnimationLoader$PendingAnimations;"))
	private static AnimationLoader.PendingAnimations fabricatedFml$animations(AnimationLoader.PendingAnimations none) {
		return ModelAnimations.pending();
	}
}
