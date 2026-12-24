package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.neoforge.OwnAttributes;
import net.minecraft.server.Bootstrap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Bootstrap.class)
abstract class BootstrapMixin {
	/** After Fabric API has noted what of the registries is the game's own. */
	@Inject(method = "bootStrap", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;wrapStreams()V", shift = At.Shift.AFTER))
	private static void ffml$neoForgesAttributes(CallbackInfo info) {
		OwnAttributes.register();
	}
}
