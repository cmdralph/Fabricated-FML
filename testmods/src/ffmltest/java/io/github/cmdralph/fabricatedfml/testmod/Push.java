package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * NeoForge asks an entity whether a fluid pushes it: in a short channel of flowing water, one that says yes drifts and
 * one that says no stays where it is.
 */
final class Push {
	private Push() {
	}

	static void check(ServerLevel level, BlockPos source) {
		BlockState wall = Blocks.STONE.defaultBlockState();
		for (BlockPos pos : BlockPos.betweenClosed(source.offset(-1, -1, -1), source.offset(2, 0, 1))) {
			level.setBlock(pos, wall, 2);
		}
		level.setBlock(source, Blocks.WATER.defaultBlockState(), 2);
		level.setBlock(source.east(), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4), 2);
		double pushed = drift(level, source, true);
		double held = drift(level, source, false);
		for (BlockPos pos : BlockPos.betweenClosed(source.offset(-1, -1, -1), source.offset(2, 0, 1))) {
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
		}
		Checks.report("push", level, pushed > 0 && held == 0 ? null
				: "flowing water moved an entity it pushes by " + pushed + " and one it doesn't by " + held);
	}

	private static double drift(ServerLevel level, BlockPos pos, boolean pushed) {
		return new Buoy(level, pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5, pushed).drift();
	}
}
