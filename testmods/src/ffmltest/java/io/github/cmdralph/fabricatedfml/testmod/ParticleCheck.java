package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/** A particle type of the mod's, made by what the mod registers for it. */
public final class ParticleCheck {
	private static final DeferredRegister<ParticleType<?>> TYPES = DeferredRegister.create(Registries.PARTICLE_TYPE, FfmlTest.ID);
	static final DeferredHolder<ParticleType<?>, SimpleParticleType> SPARK = TYPES.register("spark", () -> new SimpleParticleType(true));

	private static int asked;

	private ParticleCheck() {
	}

	static void register(IEventBus modBus) {
		TYPES.register(modBus);
	}

	static void registerClient(IEventBus modBus) {
		ParticleProvider<SimpleParticleType> none = (options, level, x, y, z, xd, yd, zd, random) -> {
			asked++;
			return null;
		};
		ParticleTable.register(modBus, none);
	}

	public static void check(Level level) {
		String problem = make();
		Checks.report("particle", level, problem == null ? ParticleTable.problem() : problem);
	}

	static @Nullable String make() {
		asked = 0;
		Minecraft.getInstance().particleEngine.createParticle(SPARK.get(), 0, 0, 0, 0, 0, 0);
		return asked == 1 ? null : "what makes the mod's particle was asked " + asked + " times";
	}
}
