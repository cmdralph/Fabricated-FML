package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(LiquidBlock.class)
abstract class LiquidBlockMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private FlowingFluid fluid;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends FlowingFluid> supplier;

	@Override
	public void ffml$fill() {
		if (fluid == null && supplier != null) fluid = supplier.get();
	}
}
