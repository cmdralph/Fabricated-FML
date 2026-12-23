package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.KeyCheck;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game asks the system which keys are held, so a check can't hold one without this. */
@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "hasControlDown", at = @At("HEAD"), cancellable = true)
	private void ffmltest$control(CallbackInfoReturnable<Boolean> result) {
		if (KeyCheck.holdsControl()) {
			result.setReturnValue(true);
		}
	}
}
