package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.registries.RegistryManager;
import org.jspecify.annotations.Nullable;

/**
 * A server lacks two of the client's types of particles, so those after them have other numbers there. What makes the
 * particles of a type stays what it was, there and after leaving, and Fabric's mods are told of the numbers.
 */
final class ParticleNumbersCheck {
	private static final Set<Identifier> MISSING = Set.of(ParticleCheck.SPARK.getId(), Identifier.withDefaultNamespace("flame"));

	private static Map<Identifier, Object> before = Map.of();
	private static @Nullable String problem;
	/** The type that is moved the furthest, and its number on the server. */
	private static @Nullable ParticleType<?> last;
	private static int there;

	private ParticleNumbersCheck() {
	}

	/** Takes a server's numbers as a client does on joining: first those that Fabric API sends, then NeoForge's. */
	static void leaving() {
		try {
			before = ParticleTable.byNumber();
			List<Identifier> types = NumbersCheck.left(BuiltInRegistries.PARTICLE_TYPE, MISSING);
			FabricNumbers.take(BuiltInRegistries.PARTICLE_TYPE, types);
			RegistryManager.applySnapshot(Map.of(BuiltInRegistries.PARTICLE_TYPE.key().identifier(),
					NumbersCheck.without(BuiltInRegistries.PARTICLE_TYPE, MISSING)), false);
			last = BuiltInRegistries.PARTICLE_TYPE.getValue(types.getLast());
			there = BuiltInRegistries.PARTICLE_TYPE.getId(last);
			problem = ParticleCheck.make();
			if (problem == null) problem = others(MISSING, "on a server");
		} catch (ReflectiveOperationException e) {
			problem = e.toString();
		}
	}

	static void left() {
		Checks.report("particle-numbers", "CLIENT", problem == null ? afterwards() : problem);
	}

	private static @Nullable String afterwards() {
		try {
			String other = others(Set.of(), "after leaving");
			if (other != null) return other;
		} catch (ReflectiveOperationException e) {
			return e.toString();
		}
		int now = BuiltInRegistries.PARTICLE_TYPE.getId(last);
		if (now == there) return "no type got another number on leaving";
		int told = FabricNumbers.told(there);
		return told == now ? null : "a Fabric mod is told that the number " + there + " became " + told + ", and it is " + now;
	}

	private static @Nullable String others(Set<Identifier> missing, String when) throws ReflectiveOperationException {
		Map<Identifier, Object> now = ParticleTable.byNumber();
		for (var entry : before.entrySet()) {
			if (missing.contains(entry.getKey()) || now.get(entry.getKey()) == entry.getValue()) continue;
			return when + " " + entry.getKey() + " is made by " + now.get(entry.getKey()) + " and not by " + entry.getValue();
		}
		return null;
	}
}
