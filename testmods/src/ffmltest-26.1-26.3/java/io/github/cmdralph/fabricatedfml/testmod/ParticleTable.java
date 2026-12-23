package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.testmod.mixin.ParticleEngineAccess;
import io.github.cmdralph.fabricatedfml.testmod.mixin.ParticleResourcesAccess;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import org.jspecify.annotations.Nullable;

/** What makes particles goes by the names of their types in NeoForge's table. */
public final class ParticleTable {
	public static boolean named;

	private static final Identifier SOUL = Identifier.withDefaultNamespace("soul");
	private static ParticleProvider<SimpleParticleType> registered;
	private static @Nullable ParticleProvider<?> swapped;

	private ParticleTable() {
	}

	static void register(IEventBus modBus, ParticleProvider<SimpleParticleType> provider) {
		registered = provider;
		modBus.addListener(RegisterParticleProvidersEvent.class, event -> event.registerSpecial(ParticleCheck.SPARK.get(), provider));
	}

	/** A mixin at the end of the constructor finds what the game registered there, and may change it. */
	public static void made(ParticleResources resources) {
		Map<Identifier, ParticleProvider<?>> table = resources.getProviders();
		if (table == null) return;
		swapped = table.get(Identifier.withDefaultNamespace("flame"));
		table.put(SOUL, swapped);
	}

	static @Nullable String problem() {
		ParticleResources resources = ((ParticleEngineAccess) Minecraft.getInstance().particleEngine).ffmltest$resources();
		Map<?, ?> table = ((ParticleResourcesAccess) resources).ffmltest$providers();
		if (table.get(ParticleCheck.SPARK.getId()) != registered) return "a mixin finds " + table.get(ParticleCheck.SPARK.getId()) + " for the mod's particle";
		if (resources.getProviders().get(ParticleCheck.SPARK.getId()) != registered) return "getProviders() doesn't have what the mod registered";
		if (swapped == null) return "a mixin at the end of the constructor found no table, or nothing in it";
		if (resources.getProviders().get(SOUL) != swapped) return "what a mixin changed at the end of the constructor is lost";
		return named ? null : "a mixin at the name of the particle's type did not run";
	}

	/** What makes each type's particles in the game's table by number, which NeoForge itself doesn't have. */
	static Map<Identifier, Object> byNumber() throws ReflectiveOperationException {
		Map<Identifier, Object> providers = new HashMap<>();
		for (Field field : ParticleResources.class.getDeclaredFields()) {
			if (field.getType() != Int2ObjectMap.class || !field.getName().equals("providers")) continue;
			field.setAccessible(true);
			Object table = field.get(((ParticleEngineAccess) Minecraft.getInstance().particleEngine).ffmltest$resources());
			for (var entry : ((Int2ObjectMap<?>) table).int2ObjectEntrySet()) {
				ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(entry.getIntKey());
				providers.put(BuiltInRegistries.PARTICLE_TYPE.getKey(type), entry.getValue());
			}
		}
		return providers;
	}
}
