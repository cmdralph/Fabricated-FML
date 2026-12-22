package io.github.cmdralph.fabricatedfml.neoforge.written;

import java.util.Set;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

abstract class BlockEntityTypeConstructor<T extends BlockEntity> extends BlockEntityType<T> {
	public BlockEntityTypeConstructor(BlockEntitySupplier<? extends T> factory, Set<Block> validBlocks, boolean onlyOpCanSetNbt) {
		super(factory, validBlocks);
		this.onlyOpCanSetNbt = onlyOpCanSetNbt;
	}
}
