package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.damagesource.DamageScaling;
import net.neoforged.neoforge.common.damagesource.IScalingFunction;
import org.spongepowered.asm.mixin.Mixin;

/** Only constants that mods add have another function than this, and no mod can add one yet. */
@Mixin(DamageScaling.class)
abstract class DamageScalingMixin {
	public IScalingFunction getScalingFunction() {
		return IScalingFunction.DEFAULT;
	}
}
