package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's own table, beside which NeoForge's has the same name. */
@Mixin(ParticleResources.class)
public interface ParticleResourcesAccess {
	@Accessor("providers")
	Int2ObjectMap<ParticleProvider<?>> ffml$providers();

	@Mutable
	@Accessor("providers")
	void ffml$setProviders(Int2ObjectMap<ParticleProvider<?>> providers);
}
