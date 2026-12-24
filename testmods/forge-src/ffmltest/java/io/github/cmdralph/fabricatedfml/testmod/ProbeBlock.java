package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import org.jetbrains.annotations.Nullable;

/**
 * Slippery only through Forge's getFriction: the block's properties keep the ordinary 0.6, so an item slides far on it
 * only if Minecraft calls the override.
 */
public final class ProbeBlock extends Block {
	private static final float SLIPPERINESS = 0.98F;

	public ProbeBlock(Properties properties) {
		super(properties);
	}

	@Override
	public float getFriction(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
		if (entity != null) {
			Checks.report("friction", entity.level(), level.getBlockState(pos).getBlock() == this ? null
					: "asked about " + pos + ", where the probe block is not");
		}
		return SLIPPERINESS;
	}

	@Override
	public void initializeClient(Consumer<IClientBlockExtensions> consumer) {
		consumer.accept(TintCheck.probe());
	}
}
