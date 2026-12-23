package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import io.github.cmdralph.fabricatedfml.neoforge.ModelAnimations;
import net.minecraft.client.resources.model.ModelBakery;
import net.neoforged.neoforge.client.entity.animation.json.AnimationLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game makes its bakery without the animations that item models ask it for. */
@Mixin(ModelBakery.class)
abstract class ModelBakeryAnimationsMixin {
	@Shadow
	@Final
	@Mutable
	private AnimationLoader.PendingAnimations pendingAnimations;

	@Inject(method = "<init>(Lnet/minecraft/client/model/geom/EntityModelSet;Lnet/minecraft/client/resources/model/sprite/SpriteGetter;Lnet/minecraft/client/renderer/PlayerSkinRenderCache;Ljava/util/Map;Ljava/util/Map;Ljava/util/Map;Lnet/minecraft/client/resources/model/ResolvedModel;)V",
			at = @At("TAIL"))
	private void fabricatedFml$animations(CallbackInfo info) {
		pendingAnimations = ModelAnimations.pending();
	}
}
