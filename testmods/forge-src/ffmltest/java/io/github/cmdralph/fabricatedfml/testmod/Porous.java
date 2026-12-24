package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** A block that hides nothing by its shape, and says itself what is drawn beside it and what is picked from it. */
final class Porous extends Block {
	/** Whether it hides the faces beside it, which the check turns on and off. */
	static volatile boolean hides;
	/** Set when a fluid beside it asks for its overlay. */
	static volatile boolean asked;

	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	static final RegistryObject<Block> BLOCK = BLOCKS.register("porous", Porous::new);

	private Porous() {
		super(BlockBehaviour.Properties.of().noOcclusion());
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
	}

	@Override
	public boolean supportsExternalFaceHiding(BlockState state) {
		return true;
	}

	@Override
	public boolean hidesNeighborFace(BlockGetter level, BlockPos pos, BlockState state, BlockState neighbor, Direction side) {
		return hides;
	}

	@Override
	public boolean shouldDisplayFluidOverlay(BlockState state, BlockAndTintGetter level, BlockPos pos, FluidState fluid) {
		asked = true;
		return true;
	}

	@Override
	public ItemStack getCloneItemStack(BlockState state, HitResult target, BlockGetter level, BlockPos pos, Player player) {
		return new ItemStack(FfmlTest.TOKEN.get());
	}
}
