package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.NumbersCheck;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client has left its world or server and ends. Forge has no event for it: its own comes while the client is still there. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "close", at = @At("HEAD"))
	private void ffmltest$left(CallbackInfo info) {
		NumbersCheck.left();
	}
}
