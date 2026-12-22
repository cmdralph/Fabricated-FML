package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.fabricmc.fabric.api.block.v1.FabricBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** Fabric API and NeoForge both give blocks this method and agree on what it does; Java needs one of them named. */
@Mixin(Block.class)
abstract class BlockDefaultsMixin implements FabricBlock {
	@Override
	public BlockState getAppearance(BlockState state, BlockAndLightGetter level, BlockPos pos, Direction side,
			@Nullable BlockState sourceState, @Nullable BlockPos sourcePos) {
		return FabricBlock.super.getAppearance(state, level, pos, side, sourceState, sourcePos);
	}
}
