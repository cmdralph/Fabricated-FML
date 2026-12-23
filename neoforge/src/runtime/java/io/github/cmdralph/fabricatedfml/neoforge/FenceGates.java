package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Optional;

import com.google.common.base.Preconditions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.WoodType;

/** Fence gates that needn't be of wood. The game's constructor takes the sounds of a block from its wood type. */
public final class FenceGates {
	/** The properties of a block, which say whether the block has the sounds in them whatever it is of. */
	public interface Sounds {
		void ffml$keepSounds(boolean keep);

		boolean ffml$keepsSounds();
	}

	private FenceGates() {
	}

	/** The properties for the game's constructor to leave as they are. */
	public static BlockBehaviour.Properties own(BlockBehaviour.Properties properties, Optional<WoodType> type, Optional<SoundEvent> open,
			Optional<SoundEvent> close) {
		Preconditions.checkArgument(type.isPresent() || open.isPresent() && close.isPresent(), "Fence gates must have a wood type or sounds set");
		((Sounds) properties).ffml$keepSounds(true);
		return properties;
	}
}
