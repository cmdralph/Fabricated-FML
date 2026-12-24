package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.level.block.FlowerBlock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(FlowerBlock.class)
abstract class FlowerBlockMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private MobEffect suspiciousStewEffect;
	@Final
	@Mutable
	@Shadow
	private int effectDuration;
	@Final
	@Shadow(remap = false)
	private Supplier<MobEffect> suspiciousStewEffectSupplier;

	@Override
	public void ffml$fill() {
		if (suspiciousStewEffect != null || suspiciousStewEffectSupplier == null) return;
		suspiciousStewEffect = suspiciousStewEffectSupplier.get();
		// Forge keeps the seconds with a supplier and counts the ticks at each question, as long as the effect is missing.
		if (!suspiciousStewEffect.isInstantenous()) effectDuration *= 20;
	}
}
