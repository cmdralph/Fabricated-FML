package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.fabricmc.fabric.api.block.v1.FabricBlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** As {@link BlockDefaultsMixin}, for block states. */
@Mixin(BlockState.class)
abstract class BlockStateDefaultsMixin implements FabricBlockState {
	@Override
	public BlockState getAppearance(BlockAndLightGetter level, BlockPos pos, Direction side, @Nullable BlockState sourceState,
			@Nullable BlockPos sourcePos) {
		return FabricBlockState.super.getAppearance(level, pos, side, sourceState, sourcePos);
	}
}
