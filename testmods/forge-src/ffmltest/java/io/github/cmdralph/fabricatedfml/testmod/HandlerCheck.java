package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * A block of the mod's that holds items only through Forge's capability: a hopper above puts an item into it, and a
 * hopper below takes it out.
 */
final class HandlerCheck implements Ticked {
	private static final int GIVE_UP_TICKS = 100;

	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final DeferredRegister<BlockEntityType<?>> TYPES =
			DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, FfmlTest.ID);
	private static final RegistryObject<CrateBlock> CRATE =
			BLOCKS.register("crate", () -> new CrateBlock(BlockBehaviour.Properties.of()));
	private static final RegistryObject<BlockEntityType<Crate>> CRATE_TYPE =
			TYPES.register("crate", () -> BlockEntityType.Builder.of(Crate::new, CRATE.get()).build(null));

	private final BlockPos pos;
	private int ticks;

	/** Builds the column around a place: a hopper with a token, the crate, and an empty hopper. */
	HandlerCheck(ServerLevel level, BlockPos pos) {
		this.pos = pos;
		level.setBlockAndUpdate(pos.below(), Blocks.HOPPER.defaultBlockState());
		level.setBlockAndUpdate(pos, CRATE.get().defaultBlockState());
		level.setBlockAndUpdate(pos.above(), Blocks.HOPPER.defaultBlockState());
		if (level.getBlockEntity(pos.above()) instanceof HopperBlockEntity upper) {
			upper.setItem(0, new ItemStack(FfmlTest.TOKEN.get()));
		}
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		TYPES.register(modBus);
	}

	@Override
	public boolean tick(ServerLevel level) {
		boolean arrived = level.getBlockEntity(pos.below()) instanceof HopperBlockEntity lower
				&& lower.getItem(0).is(FfmlTest.TOKEN.get());
		if (!arrived && ++ticks < GIVE_UP_TICKS) return false;
		Checks.run("handler", level, () -> problem(level, arrived));
		for (BlockPos each : new BlockPos[] {pos.above(), pos, pos.below()}) {
			if (level.getBlockEntity(each) instanceof Clearable full) full.clearContent();
			level.setBlockAndUpdate(each, Blocks.AIR.defaultBlockState());
		}
		return true;
	}

	private @Nullable String problem(ServerLevel level, boolean arrived) {
		if (!(level.getBlockEntity(pos) instanceof Crate crate)) return "the crate has no block entity";
		if (!arrived) return "the token never came out below; the crate's contents changed " + crate.changes + " times";
		return crate.changes == 2 ? null : "one token in and out changed the crate's contents " + crate.changes + " times";
	}

	private static final class CrateBlock extends Block implements EntityBlock {
		CrateBlock(BlockBehaviour.Properties properties) {
			super(properties);
		}

		@Override
		public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
			return new Crate(pos, state);
		}
	}

	private static final class Crate extends BlockEntity implements Clearable {
		private int changes;
		private final ItemStackHandler items = new ItemStackHandler(1) {
			@Override
			protected void onContentsChanged(int slot) {
				changes++;
			}
		};
		private final LazyOptional<IItemHandler> optional = LazyOptional.of(() -> items);

		Crate(BlockPos pos, BlockState state) {
			super(CRATE_TYPE.get(), pos, state);
		}

		@Override
		public <T> LazyOptional<T> getCapability(Capability<T> asked, @Nullable Direction side) {
			return asked == ForgeCapabilities.ITEM_HANDLER ? optional.cast() : super.getCapability(asked, side);
		}

		@Override
		public void invalidateCaps() {
			super.invalidateCaps();
			optional.invalidate();
		}

		@Override
		public void clearContent() {
			items.setStackInSlot(0, ItemStack.EMPTY);
		}
	}
}
