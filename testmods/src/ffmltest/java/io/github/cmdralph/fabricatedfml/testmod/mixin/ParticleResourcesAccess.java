package io.github.cmdralph.fabricatedfml.testmod.mixin;

import java.util.Map;

import net.minecraft.client.particle.ParticleResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Up to 26.3 the game's own field of this name has another type. */
@Mixin(ParticleResources.class)
public interface ParticleResourcesAccess {
	@Accessor("providers")
	Map<?, ?> ffmltest$providers();
}
