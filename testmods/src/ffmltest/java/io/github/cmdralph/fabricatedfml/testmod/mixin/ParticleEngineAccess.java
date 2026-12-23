package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ParticleEngine.class)
public interface ParticleEngineAccess {
	@Accessor("resourceManager")
	ParticleResources ffmltest$resources();
}
