package io.github.cmdralph.fabricatedfml.neoforge.mixin.standalone;

import io.github.cmdralph.fabricatedfml.neoforge.StandaloneModels;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's reload makes a bakery without standalone models: it gets those that were found with the game's. */
@Mixin(ModelBakery.class)
abstract class ModelBakeryMixin {
	@Shadow
	@Final
	@Mutable
	private StandaloneModelLoader.LoadedModels standaloneModels;

	@Inject(method = "<init>(Lnet/minecraft/client/model/geom/EntityModelSet;Lnet/minecraft/client/resources/model/sprite/SpriteGetter;Lnet/minecraft/client/renderer/PlayerSkinRenderCache;Ljava/util/Map;Ljava/util/Map;Ljava/util/Map;Lnet/minecraft/client/resources/model/ResolvedModel;)V", at = @At("TAIL"))
	private void ffml$standalone(CallbackInfo info) {
		standaloneModels = StandaloneModels.baking((ModelBakery) (Object) this);
	}
}
