package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * As Forge's constructor and initialiser: each layer chunks are drawn in has its number, by which Forge's sets of layers
 * hold it, and every other render type has none. Without the numbers every set would be the solid layer alone.
 */
@Mixin(RenderType.class)
abstract class RenderTypeMixin {
	@Shadow(remap = false)
	private int chunkLayerId;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$noLayer(CallbackInfo ci) {
		chunkLayerId = -1;
	}

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$layers(CallbackInfo ci) {
		ffml$number();
	}

	@Unique
	private static void ffml$number() {
		int id = 0;
		for (RenderType layer : RenderType.chunkBufferLayers()) ((RenderTypeMixin) (Object) layer).chunkLayerId = id++;
	}
}
