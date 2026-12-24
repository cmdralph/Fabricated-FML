package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(StairBlock.class)
abstract class StairBlockMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private Block base;
	@Final
	@Mutable
	@Shadow
	private BlockState baseState;
	@Final
	@Shadow(remap = false)
	private Supplier<BlockState> stateSupplier;

	@Override
	public void ffml$fill() {
		if (stateSupplier == null) return;
		baseState = stateSupplier.get();
		base = baseState.getBlock();
	}
}
