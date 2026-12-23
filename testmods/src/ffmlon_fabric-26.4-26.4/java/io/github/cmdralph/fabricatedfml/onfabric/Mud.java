package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import org.jspecify.annotations.Nullable;

/** A NeoForge mod's fluid with answers of its own, for which the game has to ask every fluid. */
final class Mud extends BaseFlowingFluid {
	Mud(Properties properties, Supplier<LiquidBlock> block) {
		super(properties, block);
	}

	@Override
	public boolean supportsBoating(AbstractBoat boat) {
		return true;
	}

	@Override
	public boolean canHydrate(FluidState state, BlockGetter level, BlockState source, BlockPos pos) {
		return true;
	}

	@Override
	public PathType getBlockPathType(FluidState state, BlockGetter level, BlockPos pos, @Nullable Mob mob, boolean canFluidLog) {
		return PathType.WATER;
	}

	@Override
	public PathType getAdjacentBlockPathType(FluidState state, BlockGetter level, BlockPos pos, @Nullable Mob mob, PathType original) {
		return PathType.WATER_BORDER;
	}
}
