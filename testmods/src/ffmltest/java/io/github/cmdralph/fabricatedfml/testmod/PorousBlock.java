package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * A block that hides nothing by its shape and says itself what a fluid beside it draws: no face towards it from the
 * north, and the fluid's overlay on it.
 */
public final class PorousBlock extends Block {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	static final DeferredBlock<PorousBlock> POROUS = BLOCKS.registerBlock("porous", PorousBlock::new,
			() -> Properties.of().noOcclusion());

	private PorousBlock(Properties properties) {
		super(properties);
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
	}

	@Override
	public boolean shouldHideAdjacentFluidFace(BlockState state, Direction selfFace, FluidState adjacentFluid) {
		return selfFace == Direction.SOUTH;
	}

	@Override
	public boolean shouldDisplayFluidOverlay(BlockState state, BlockAndLightGetter level, BlockPos pos, FluidState fluidState) {
		return true;
	}
}
