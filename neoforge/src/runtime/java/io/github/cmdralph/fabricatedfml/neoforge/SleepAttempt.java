package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.function.Supplier;

import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;

/**
 * NeoForge's say over going to bed ({@code CanPlayerSleepEvent}). The game checks and starts the sleep in one method: mods
 * are asked just before it starts, or with what the game finds wrong, and where they allow the sleep all the same, the
 * method runs once more with its checks answered.
 */
public final class SleepAttempt {
	/** The attempt in progress on the server's thread, or null. */
	private static @Nullable SleepAttempt current;

	private boolean asked;
	private boolean allowed;

	private SleepAttempt() {
	}

	public static Either<Player.BedSleepingProblem, Unit> around(ServerPlayer player, BlockPos pos,
			Supplier<Either<Player.BedSleepingProblem, Unit>> game) {
		SleepAttempt outer = current;
		SleepAttempt attempt = current = new SleepAttempt();

		try {
			Either<Player.BedSleepingProblem, Unit> found = game.get();

			if (attempt.asked || found.left().isEmpty()) {
				return found;
			}

			attempt.asked = true;
			Either<Player.BedSleepingProblem, Unit> decided = EventHooks.canPlayerStartSleeping(player, pos, found);

			if (decided.left().isPresent()) {
				return decided;
			}

			attempt.allowed = true;
			return game.get();
		} finally {
			current = outer;
		}
	}

	/** @return the problem mods have with a sleep the game finds nothing wrong with, or null */
	public static @Nullable Either<Player.BedSleepingProblem, Unit> beforeSleep(ServerPlayer player, BlockPos pos) {
		if (current == null || current.asked) {
			return null;
		}

		current.asked = true;
		Either<Player.BedSleepingProblem, Unit> decided = EventHooks.canPlayerStartSleeping(player, pos, Either.right(Unit.INSTANCE));
		return decided.left().isPresent() ? decided : null;
	}

	public static boolean checksAnswered() {
		return current != null && current.allowed;
	}

	/** NeoForge lets one sleep in a bed that faces no way without any check. */
	public static void answerChecks() {
		if (current != null) {
			current.allowed = true;
		}
	}
}
