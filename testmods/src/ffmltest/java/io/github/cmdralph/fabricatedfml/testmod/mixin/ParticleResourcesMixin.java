package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.ParticleTable;
import net.minecraft.client.particle.ParticleResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleResources.class)
abstract class ParticleResourcesMixin {
	@Inject(method = "<init>", at = @At("RETURN"))
	private void ffmltest$made(CallbackInfo info) throws ReflectiveOperationException {
		ParticleTable.made((ParticleResources) (Object) this);
	}
}
