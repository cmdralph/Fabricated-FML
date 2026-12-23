package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Map;

import io.github.cmdralph.fabricatedfml.testmod.mixin.ParticleEngineAccess;
import io.github.cmdralph.fabricatedfml.testmod.mixin.ParticleResourcesAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import org.jspecify.annotations.Nullable;

/** What makes particles is a registry from 26.4 on. */
public final class ParticleTable {
	public static boolean named;

	private static ParticleProvider<SimpleParticleType> registered;

	private ParticleTable() {
	}

	static void register(IEventBus modBus, ParticleProvider<SimpleParticleType> provider) {
		registered = provider;
		DependentDeferredRegister.ParticleProviders providers = DependentDeferredRegister.createParticleProviders(FfmlTest.ID);
		providers.registerProvider(ParticleCheck.SPARK, () -> provider);
		providers.register(modBus);
	}

	/** The game's own table is as it was. */
	public static void made(ParticleResources resources) {
	}

	static @Nullable String problem() {
		Map<?, ?> table = ((ParticleResourcesAccess) ((ParticleEngineAccess) Minecraft.getInstance().particleEngine).ffmltest$resources()).ffmltest$providers();
		return table.get(ParticleCheck.SPARK.get()) == registered ? null : "the game has " + table.get(ParticleCheck.SPARK.get()) + " for the mod's particle";
	}

	/** The game's table goes by the types themselves. */
	static Map<Identifier, Object> byNumber() {
		return Map.of();
	}
}
