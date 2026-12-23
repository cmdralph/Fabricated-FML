package io.github.cmdralph.fabricatedfml.probe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Where the probe tries things: high over chunks far from the spawn, which are loaded but don't tick, so that only the
 * probe ticks what it puts there and can write down what that throws.
 */
final class TestArea {
	static final BlockPos ORIGIN = new BlockPos(1024, 200, 1024);
	/** Places a block and tells no neighbour, so that it stays as it is where nothing holds it. */
	static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

	private final ServerLevel level;

	/**
	 * The level saves nothing until {@link #leave}: the game saves changed chunks whenever it has the time, and a block entity
	 * may write another thing the first time than later.
	 */
	TestArea(ServerLevel level) {
		this.level = level;
		level.noSave = true;
	}

	void leave() {
		level.noSave = false;
	}

	ServerLevel level() {
		return level;
	}

	/** Each tick, or the chunks would be let go. */
	void load() {
		int x = ORIGIN.getX() >> 4;
		int z = ORIGIN.getZ() >> 4;
		for (int dx = -1; dx <= 2; dx++) {
			for (int dz = -1; dz <= 2; dz++) {
				level.getChunk(x + dx, z + dz);
			}
		}
	}

	/** NeoForge's player without a client, empty-handed beside a place and looking level. */
	FakePlayer player(BlockPos beside) {
		FakePlayer player = FakePlayerFactory.getMinecraft(level);
		player.getInventory().clearContent();
		player.setPos(beside.getX() + 2.5, beside.getY(), beside.getZ() + 0.5);
		player.setYRot(0);
		player.setXRot(0);
		return player;
	}

	/** Uses a stack on the top of a block, and says how that went. */
	String useOn(FakePlayer player, ItemStack stack, BlockPos pos) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
		InteractionResult result = player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
		return result.getClass().getSimpleName();
	}

	/** Empties a place and what is around it: a block may have put more beside it, a use may have left things. */
	void clear(Findings findings, BlockPos pos) {
		BlockState air = Blocks.AIR.defaultBlockState();
		for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 2, 1))) {
			findings.guard("clearing after a block", () -> level.setBlock(near, air, QUIETLY));
		}
		findings.guard("removing entities", () -> level.getEntities((Entity) null, new AABB(pos).inflate(8),
				entity -> !(entity instanceof Player)).forEach(Entity::discard));
	}
}
