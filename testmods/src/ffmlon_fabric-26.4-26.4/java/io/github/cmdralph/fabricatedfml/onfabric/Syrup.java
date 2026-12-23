package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Supplier;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

/** A fluid with the game's own word for how strong its current is. */
final class Syrup extends BaseFlowingFluid {
	Syrup(Properties properties, Supplier<LiquidBlock> block) {
		super(properties, block);
	}

	@Override
	public double getFlowScale(Level level) {
		return 0.014;
	}
}
