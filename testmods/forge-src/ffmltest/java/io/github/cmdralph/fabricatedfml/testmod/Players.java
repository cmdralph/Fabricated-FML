package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;

/** Fake players of the checks' own, so that what one does to its player stays there, and what the checks do with them. */
final class Players {
	private Players() {
	}

	static FakePlayer fake(ServerLevel level, String name) {
		String id = "ffmltest-" + name;
		FakePlayer player = FakePlayerFactory.get(level,
				new GameProfile(UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)), id.substring(0, Math.min(16, id.length()))));
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		return player;
	}

	/** Uses a stack, as a click on the top of a block does. */
	static void use(ServerLevel level, FakePlayer player, BlockPos pos, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false));
	}

	/** Takes away what a check put around a place: its blocks, and the items lying there. */
	static void clear(ServerLevel level, BlockPos pos) {
		for (BlockPos each : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
			level.setBlockAndUpdate(each, Blocks.AIR.defaultBlockState());
		}
		level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).forEach(ItemEntity::discard);
	}
}
