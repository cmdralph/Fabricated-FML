package io.github.cmdralph.fabricatedfml.neoforge.mixin.sprites;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.SpriteMetadata;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SpriteSourceList.class)
abstract class SpriteSourceListMixin {
	/** NeoForge's method for a source does the game's unless the source says otherwise. */
	@WrapOperation(method = "lambda$list$0", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/atlas/SpriteSource;run(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/client/renderer/texture/atlas/SpriteSource$Output;)V"))
	private static void fabricatedFml$run(SpriteSource source, ResourceManager manager, SpriteSource.Output output,
			Operation<Void> original) {
		if (SpriteMetadata.ADDITIONAL.isBound()) {
			source.run(manager, output, SpriteMetadata.ADDITIONAL.get());
		} else {
			original.call(source, manager, output);
		}
	}
}
