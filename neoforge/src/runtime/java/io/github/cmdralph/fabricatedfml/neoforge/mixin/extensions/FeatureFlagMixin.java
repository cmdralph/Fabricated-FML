package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.flag.FeatureFlag;
import org.spongepowered.asm.mixin.Mixin;

/** Whether a mod added the flag. */
@Mixin(FeatureFlag.class)
public abstract class FeatureFlagMixin {
	public boolean modded;

	public boolean isModded() {
		return modded;
	}
}
