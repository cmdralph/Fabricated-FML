package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import io.github.cmdralph.fabricatedfml.forge.WrappedModels;
import net.minecraft.client.resources.model.ModelManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Once models are baked, those drawn through Fabric's renderer say what layer of the game's table their blocks are in. */
@Mixin(ModelManager.class)
abstract class ModelManagerMixin {
	@Inject(method = "apply", at = @At("TAIL"))
	private void ffml$wrappedLayers(CallbackInfo ci) {
		WrappedModels.layers(((ModelManager) (Object) this).getBlockModelShaper(), BlockLayersAccess.ffml$byBlock());
	}
}
