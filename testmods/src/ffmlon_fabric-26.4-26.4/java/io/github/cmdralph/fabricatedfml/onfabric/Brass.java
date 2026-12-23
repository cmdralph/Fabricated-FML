package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Supplier;

import net.minecraft.world.level.block.LiquidBlock;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

/** A fluid that has its answer on boats from an interface. */
final class Brass extends BaseFlowingFluid implements Buoyant {
	Brass(Properties properties, Supplier<LiquidBlock> block) {
		super(properties, block);
	}
}
