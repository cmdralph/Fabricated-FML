package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Slippery only through NeoForge's getFriction: the block's properties keep the ordinary 0.6, so an item slides far on
 * it only if Minecraft calls the override.
 */
public final class ProbeBlock extends Block {
	private static final float SLIPPERINESS = 0.98F;

	/** How often one of these blocks was told that it is in the world. */
	static int placed;

	public ProbeBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
		super.onPlace(state, level, pos, oldState, movedByPiston);
		if (!level.isClientSide()) placed++;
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
	public boolean addRunningEffects(BlockState state, Level level, BlockPos pos, Entity entity) {
		Underfoot.ran = true;
		return true;
	}

	@Override
	public boolean addLandingEffects(BlockState state, ServerLevel level, BlockPos pos, BlockState landedOn, LivingEntity entity,
			int particles) {
		Underfoot.landed = true;
		return true;
	}
}
