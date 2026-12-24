package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;
import org.jetbrains.annotations.Nullable;

/** A mod's ticket on a chunk far from everything keeps it loaded and ticking its entities. */
final class TicketCheck implements Ticked {
	private static final int AWAY = 1600; // blocks
	private static final int SETTLE_TICKS = 20; // longer than a chunk that was only looked at stays
	private static final int GIVE_UP_TICKS = 180;

	private final BlockPos far;
	private final boolean idle;
	private @Nullable String refused;
	private int ticks;

	TicketCheck(ServerLevel level, BlockPos near) {
		far = near.offset(AWAY, 0, AWAY);
		idle = !level.isPositionEntityTicking(far);
		try {
			if (!force(level, true)) refused = "the ticket was not taken";
		} catch (RuntimeException | LinkageError e) {
			refused = "taking the ticket ended with " + e;
		}
	}

	private boolean force(ServerLevel level, boolean add) {
		ChunkPos chunk = new ChunkPos(far);
		return ForgeChunkManager.forceChunk(level, FfmlTest.ID, far, chunk.x, chunk.z, add, false);
	}

	@Override
	public boolean tick(ServerLevel level) {
		boolean ticking = level.isPositionEntityTicking(far);
		if (++ticks < SETTLE_TICKS || !ticking && ticks < GIVE_UP_TICKS) return false;
		Checks.run("ticket", level, () -> {
			if (refused != null) return refused;
			if (!force(level, false)) return "the ticket was not given back";
			if (!idle) return "the chunk at " + far + " was ticking before the mod asked for it";
			return ticking ? null : "the chunk at " + far + " never ticked entities under the mod's ticket";
		});
		return true;
	}
}
