package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The slide check, run by a server's ticks: a lane of probe blocks and one of stone high over the world's spawn, an
 * item pushed along each, and how far each slid. The same on an empty dedicated server, in a force-loaded chunk, and
 * in singleplayer, where it waits for the player so that the client sees it all.
 */
public final class Scenario {
	private static final int HEIGHT = 250; // out of a player's reach
	private static final int LENGTH = 5;
	private static final int APART = 3; // item entities closer than this could merge
	private static final double PUSH = 0.1;
	private static final int JOIN_TICKS = 40;
	private static final int LAND_TICKS = 10;
	private static final int SLIDE_TICKS = 10;
	private static final int WATCH_TICKS = 40;
	private static final int TRAVEL_TICKS = 60;
	private static final int GIVE_UP_TICKS = 200;

	private enum Step { WAIT, LOAD, LAND, SLIDE, WATCH, TRAVEL, DONE }

	private Step step = Step.WAIT;
	private int ticks; // in this step
	private BlockPos start; // the probe lane's first block
	private ItemEntity onProbe;
	private ItemEntity onStone;
	private double pushedAt;
	private boolean shown;
	private Vec3 left; // where the player was before the trip

	public void tick(MinecraftServer server) {
		ServerLevel level = server.overworld();
		boolean alone = server.isDedicatedServer();
		switch (step) {
			case WAIT -> {
				if (alone || !level.players().isEmpty() && ++ticks >= JOIN_TICKS) {
					load(level);
					next(Step.LOAD);
				}
			}
			case LOAD -> {
				if (level.isPositionEntityTicking(start)) {
					build(level);
					next(Step.LAND);
				} else {
					giveUpAfter(level, "the chunk at " + start + " never ticked entities");
				}
			}
			case LAND -> {
				if (++ticks >= LAND_TICKS && onProbe.onGround() && onStone.onGround()) {
					pushedAt = onProbe.getX();
					onProbe.setDeltaMovement(PUSH, 0, 0);
					onStone.setDeltaMovement(PUSH, 0, 0);
					next(Step.SLIDE);
				} else {
					giveUpAfter(level, "the items never came to rest on the lanes");
				}
			}
			case SLIDE -> {
				if (++ticks == SLIDE_TICKS) {
					judge(level);
					next(Step.WATCH);
				}
			}
			case WATCH -> {
				if (!alone && ticks == 0) breakBlock(level);
				if (alone || ++ticks >= WATCH_TICKS) {
					cleanUp(level);
				}
			}
			case TRAVEL -> {
				if (++ticks == WATCH_TICKS) {
					ServerPlayer player = level.players().getFirst();
					left = player.position();
					// Above the nether's roof.
					travel(player, server.getLevel(Level.NETHER), left.with(Direction.Axis.Y, 200));
				} else if (ticks == WATCH_TICKS + TRAVEL_TICKS) {
					travel(server.getPlayerList().getPlayers().getFirst(), level, left);
					next(Step.DONE);
				}
			}
			case DONE -> {
				if (alone && !shown && !level.players().isEmpty()) {
					show(level);
					next(Step.TRAVEL);
				}
			}
		}
	}

	private void next(Step following) {
		step = following;
		ticks = 0;
	}

	private void giveUpAfter(ServerLevel level, String why) {
		if (++ticks >= GIVE_UP_TICKS) {
			Checks.report("slide", level, why);
			cleanUp(level);
		}
	}

	private void load(ServerLevel level) {
		BlockPos spawn = level.getRespawnData().pos();
		// Both lanes inside one chunk.
		start = new BlockPos((spawn.getX() & ~15) + 2, HEIGHT, (spawn.getZ() & ~15) + 4);
		int x = start.getX() >> 4;
		int z = start.getZ() >> 4;
		level.setChunkForced(x, z, true);
		// Entities tick once the chunks two around are complete. Making them now leaves only that to wait for, however
		// busy the machine is.
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				level.getChunk(x + dx, z + dz);
			}
		}
	}

	private void build(ServerLevel level) {
		// A run that was stopped halfway leaves its items in the world.
		level.getEntitiesOfClass(ItemEntity.class, new AABB(start.getX(), HEIGHT, start.getZ(),
				start.getX() + LENGTH, HEIGHT + 3, start.getZ() + APART + 1)).forEach(ItemEntity::discard);
		lane(level, start, FfmlTest.PROBE.get().defaultBlockState());
		lane(level, start.south(APART), Blocks.STONE.defaultBlockState());
		Underfoot.check(level, start);
		Push.check(level, start.south(2 * APART));
		ServerEventsCheck.check(level, start.south(3 * APART));
		DrownCheck.check(level, start.south(3 * APART));
		BowCheck.check(level, start.south(3 * APART));
		WorldCheck.check(level, start.south(4 * APART).above(6));
		LivingCheck.check(level, start.south(5 * APART).above(6));
		WorldGenCheck.check(level);
		onProbe = drop(level, start);
		onStone = drop(level, start.south(APART));
	}

	private static void lane(ServerLevel level, BlockPos from, BlockState floor) {
		for (int i = 0; i < LENGTH; i++) {
			level.setBlockAndUpdate(from.east(i), floor);
			level.setBlockAndUpdate(from.east(i).above(), Blocks.AIR.defaultBlockState());
		}
	}

	private static ItemEntity drop(ServerLevel level, BlockPos floor) {
		ItemEntity item = new ItemEntity(level, floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5,
				new ItemStack(FfmlTest.TOKEN.get()), 0, 0, 0);
		item.setNeverPickUp();
		level.addFreshEntity(item);
		return item;
	}

	/** On a dedicated server all is over when a player joins, whose client has yet to see an item on the mod's block. */
	private void show(ServerLevel level) {
		shown = true;
		BlockPos beside = level.players().getFirst().blockPosition().above(3);
		level.setBlockAndUpdate(beside, FfmlTest.PROBE.get().defaultBlockState());
		drop(level, beside);
	}

	private static void travel(ServerPlayer player, ServerLevel to, Vec3 place) {
		player.teleportTo(to, place.x, place.y, place.z, Set.of(), player.getYRot(), player.getXRot(), true);
	}

	/** Beside the player, whose client then asks the block's model for its particles. */
	private static void breakBlock(ServerLevel level) {
		BlockPos above = level.players().getFirst().blockPosition().above(3);
		level.setBlockAndUpdate(above, Blocks.STONE.defaultBlockState());
		level.destroyBlock(above, false);
	}

	private void judge(ServerLevel level) {
		double probe = onProbe.getX() - pushedAt;
		double stone = onStone.getX() - pushedAt;
		// With the override honoured the probe lane carries an item about three times as far as stone.
		Checks.report("slide", level, stone > 0.1 && probe > 2 * stone ? null
				: "an item slid " + probe + " blocks on the probe block and " + stone + " on stone");
	}

	private void cleanUp(ServerLevel level) {
		if (onProbe != null) {
			onProbe.discard();
			onStone.discard();
		}
		level.setChunkForced(start.getX() >> 4, start.getZ() >> 4, false);
		next(level.players().isEmpty() ? Step.DONE : Step.TRAVEL);
		Checks.done(level);
	}
}
