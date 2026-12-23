package io.github.cmdralph.fabricatedfml.neoforge;

import net.fabricmc.fabric.api.registry.FuelValueEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.flag.FeatureFlagSet;

/** What Fabric API tells a mod that adds fuels. */
public record FuelContext(HolderLookup.Provider registries, FeatureFlagSet enabledFeatures, int baseSmeltTime)
		implements FuelValueEvents.Context {
}
