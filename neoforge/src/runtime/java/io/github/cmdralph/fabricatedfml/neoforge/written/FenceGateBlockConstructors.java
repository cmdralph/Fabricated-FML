package io.github.cmdralph.fabricatedfml.neoforge.written;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.jspecify.annotations.Nullable;

import io.github.cmdralph.fabricatedfml.neoforge.FenceGates;

/** Blocks get {@code getAppearance} from both Fabric API and NeoForge, which javac wants settled. */
abstract class FenceGateBlockConstructors extends FenceGateBlock {
	public FenceGateBlockConstructors(Properties properties, SoundEvent open, SoundEvent close) {
		this(Optional.empty(), properties, Optional.of(open), Optional.of(close));
	}

	public FenceGateBlockConstructors(Optional<WoodType> type, Properties properties, Optional<SoundEvent> open, Optional<SoundEvent> close) {
		super(type.orElse(WoodType.OAK), FenceGates.own(properties, type, open, close));
		openSound = open.orElse(openSound);
		closeSound = close.orElse(closeSound);
	}

	@Override
	public abstract BlockState getAppearance(BlockState state, BlockAndLightGetter level, BlockPos pos, Direction side, @Nullable BlockState sourceState,
			@Nullable BlockPos sourcePos);
}
