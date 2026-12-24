package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

/**
 * Forge adds a way to bake a model with other textures, beside the game's, which Fabric API's model loading changes. With
 * the usual textures the two mean the same, so the game's answers and Fabric mods see the model.
 */
// Named in Intermediary and nothing renamed: Forge's method is in no mapping, which the renaming would report.
@Mixin(targets = "net.minecraft.class_1088$class_7778", remap = false)
abstract class ModelBakerMixin {
	/** The game's {@code bake(ResourceLocation, ModelState)}. */
	@Shadow
	public abstract BakedModel method_45873(ResourceLocation location, ModelState state);

	@Shadow
	public abstract Function<Material, TextureAtlasSprite> getModelTextureGetter();

	@Inject(method = "bake(Lnet/minecraft/class_2960;Lnet/minecraft/class_3665;Ljava/util/function/Function;)Lnet/minecraft/class_1087;",
			at = @At("HEAD"), cancellable = true)
	private void ffml$gamesBake(ResourceLocation location, ModelState state, Function<Material, TextureAtlasSprite> sprites,
			CallbackInfoReturnable<BakedModel> cir) {
		if (sprites == getModelTextureGetter()) cir.setReturnValue(method_45873(location, state));
	}
}
