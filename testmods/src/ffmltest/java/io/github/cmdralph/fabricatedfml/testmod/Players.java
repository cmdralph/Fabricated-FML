package io.github.cmdralph.fabricatedfml.testmod;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Fake players of the checks' own, so that what one does to its player stays there, and the clearing up after them. */
final class Players {
	private Players() {
	}

	static GameProfile profile(String name) {
		return new GameProfile(UUID.nameUUIDFromBytes(("ffmltest-" + name).getBytes(StandardCharsets.UTF_8)), name);
	}

	/** Takes away what a check put around a place: its blocks, and what they dropped. */
	static void clear(ServerLevel level, BlockPos pos) {
		for (BlockPos each : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 1, 1))) {
			level.setBlockAndUpdate(each, Blocks.AIR.defaultBlockState());
		}

		level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).forEach(ItemEntity::discard);
	}
}
