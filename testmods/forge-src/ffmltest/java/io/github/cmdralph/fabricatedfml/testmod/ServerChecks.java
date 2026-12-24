package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The checks that need the server's level and its test chunk. */
final class ServerChecks {
	private ServerChecks() {
	}

	/**
	 * Makes the checks that are over at once and starts those that need ticks. Places are counted from the chunk's
	 * corner: most checks share one, as each leaves it empty for the next.
	 */
	static List<Ticked> start(ServerLevel level, BlockPos corner) {
		BlockPos shared = corner.offset(11, 0, 12);
		TickCheck.check(level);
		ConfigCheck.check(level);
		NewRegistryCheck.check(level);
		DataCheck.check(level);
		FoodCheck.check(level);
		DropsCheck.check(level);
		WorldGenCheck.check(level);
		EventsCheck.check(level);
		LootCheck.check(level, shared);
		CapabilityCheck.check(level, shared);
		SpawnCheck.check(level, shared);
		BlocksCheck.check(level, shared);
		MadeCheck.check(level, shared);
		WorkCheck.check(level, shared);
		BrewCheck.check(level, shared);
		SleepCheck.check(level, shared);
		LivingCheck.check(level, shared);
		FluidCheck.check(level, shared);
		AttributeCheck.check(level, shared);
		return List.of(new HandlerCheck(level, corner.offset(2, 0, 12)), new TicketCheck(level, shared));
	}
}
