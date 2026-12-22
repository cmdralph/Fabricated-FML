package io.github.cmdralph.fabricatedfml.neoforge.mixin.clienttick;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Shadow
	private boolean gameLoadFinished;

	@Inject(method = "tick", at = @At("HEAD"))
	private void ffml$beforeTick(CallbackInfo info) {
		if (gameLoadFinished) ClientHooks.fireClientTickPre();
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void ffml$afterTick(CallbackInfo info) {
		if (gameLoadFinished) ClientHooks.fireClientTickPost();
	}
}
