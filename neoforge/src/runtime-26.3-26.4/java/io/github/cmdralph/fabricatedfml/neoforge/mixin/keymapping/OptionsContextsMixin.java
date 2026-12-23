package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own keys that work in a world only. */
@Mixin(Options.class)
abstract class OptionsContextsMixin {
	@Shadow
	private void configureDefaultConflictContexts() {
		throw new AssertionError();
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;load()V"))
	private void ffml$contexts(CallbackInfo info) {
		configureDefaultConflictContexts();
	}
}
