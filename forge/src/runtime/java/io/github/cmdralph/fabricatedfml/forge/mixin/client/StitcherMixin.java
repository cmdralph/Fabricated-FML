package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.texture.Stitcher;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As Forge's initialiser: where Forge's stitcher says which sprites did not fit. */
@Mixin(Stitcher.class)
abstract class StitcherMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private static Logger LOGGER;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$logger(CallbackInfo ci) {
		LOGGER = LogUtils.getLogger();
	}
}
