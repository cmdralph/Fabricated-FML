package io.github.cmdralph.fabricatedfml.forge;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.ForgeEventFactory;

/** What Forge and Fabric API each make of the question whether a player may sleep at this time. */
public final class Sleeping {
	private Sleeping() {
	}

	/**
	 * The answer to the game's "is it day". Both are asked, Forge's listeners and Fabric API's; where Forge's answer is not
	 * the one the time of day gives, a listener decided it.
	 *
	 * @param fabric what the game answers, with what Fabric API's listeners made of it
	 */
	public static boolean day(Player player, Optional<BlockPos> bed, boolean fabric) {
		boolean forge = !ForgeEventFactory.fireSleepingTimeCheck(player, bed);
		return forge == player.level().isDay() ? fabric : forge;
	}
}
