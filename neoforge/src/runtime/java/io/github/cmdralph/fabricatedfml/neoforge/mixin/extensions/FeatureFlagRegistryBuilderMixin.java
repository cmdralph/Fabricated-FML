package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.resources.Identifier;
import net.minecraft.world.flag.FeatureFlag;
import net.minecraft.world.flag.FeatureFlagRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Flags of mods. The game's limit of 64 flags stays, and the mod that goes over it gets the game's error. */
@Mixin(value = FeatureFlagRegistry.Builder.class, priority = 500)
public abstract class FeatureFlagRegistryBuilderMixin {
	@Shadow
	public abstract FeatureFlag create(Identifier name);

	public FeatureFlag create(Identifier name, boolean modded) {
		FeatureFlag flag = create(name);
		flag.modded = modded;
		return flag;
	}
}
