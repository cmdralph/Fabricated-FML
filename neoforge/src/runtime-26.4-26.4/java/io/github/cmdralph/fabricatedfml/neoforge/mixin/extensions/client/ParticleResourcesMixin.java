package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.concurrent.atomic.AtomicReference;

import com.mojang.serialization.Lifecycle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ParticleResources.class)
abstract class ParticleResourcesMixin {
	@Shadow
	private static <T extends ParticleOptions> void register(WritableRegistry<ParticleProvider<?>> registry, ParticleType<T> type,
			ParticleResources.SpriteParticleRegistration<T> registration) {
		throw new AssertionError();
	}

	@Shadow
	private static ResourceKey<ParticleProvider<?>> particleTypeKey(ParticleType<?> type) {
		throw new AssertionError();
	}

	/** The game's own method gives the particle its sprites. What it registers stays aside: the caller registers it. */
	public static <T extends ParticleOptions> ParticleProvider<T> instantiateSpriteParticleRegistration(ParticleType<T> type,
			ParticleResources.SpriteParticleRegistration<T> registration) {
		AtomicReference<ParticleProvider<T>> made = new AtomicReference<>();
		register(new MappedRegistry<>(particleTypeKey(type).registryKey(), Lifecycle.stable()), type, sprites -> {
			made.set(registration.create(sprites));
			return made.get();
		});
		return made.get();
	}
}
