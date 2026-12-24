package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.forge.LoadStage;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric closes the registries right after the game notes its thread, before this call. The priority puts this behind
 * whatever Fabric mods do at the same place.
 */
@Mixin(value = Minecraft.class, priority = 1500)
abstract class MinecraftRunMixin {
	@Inject(method = "run", at = @At(value = "INVOKE", target = "Ljava/lang/Runtime;getRuntime()Ljava/lang/Runtime;"))
	private void ffml$openRegistries(CallbackInfo info) {
		LoadStage.open();
	}
}
