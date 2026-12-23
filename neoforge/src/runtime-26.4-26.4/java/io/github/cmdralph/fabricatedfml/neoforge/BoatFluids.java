package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Set;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.Fluid;

/** Which fluids say for themselves whether they carry boats. NeoForge has every fluid say it, which a Fabric mod's can't. */
public final class BoatFluids {
	private static final Set<String> OURS = Set.copyOf(LaunchState.get().packs());

	private BoatFluids() {
	}

	/** Whether it is one of the game's or of a NeoForge mod's. */
	@SuppressWarnings("deprecation")
	public static boolean isAnswered(Fluid fluid) {
		String namespace = fluid.builtInRegistryHolder().key().identifier().getNamespace();
		return namespace.equals(Identifier.DEFAULT_NAMESPACE) || OURS.contains(namespace);
	}
}
