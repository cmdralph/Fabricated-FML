package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/** What a mod decides about mobs that spawn: whether one does, and where the game may put a type of mob. */
final class SpawnCheck {
	private static volatile boolean cancelling;
	private static volatile boolean noPigs;
	private static volatile boolean walkers;

	private SpawnCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, SpawnPlacementRegisterEvent.class, event -> {
			event.register(Walker.TYPE.get(), SpawnPlacements.Type.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
					(type, level, reason, pos, random) -> walkers, SpawnPlacementRegisterEvent.Operation.REPLACE);
			event.register(EntityType.PIG, (type, level, reason, pos, random) -> !noPigs,
					SpawnPlacementRegisterEvent.Operation.AND);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MobSpawnEvent.FinalizeSpawn.class, event -> {
			if (cancelling && !event.getEntity().level().isClientSide()) event.setSpawnCancelled(true);
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("spawning", level, () -> {
			level.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
			try {
				String problem = finalizing(level, pos);
				return problem != null ? problem : placements(level, pos);
			} finally {
				cancelling = false;
				noPigs = false;
				walkers = false;
				level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
			}
		});
	}

	private static @Nullable String finalizing(ServerLevel level, BlockPos pos) {
		cancelling = true;
		Entity stopped = EntityType.PIG.spawn(level, pos, MobSpawnType.COMMAND);
		cancelling = false;
		boolean entered = stopped != null && stopped.isAddedToWorld();
		if (stopped != null) stopped.discard();
		Entity spawned = EntityType.PIG.spawn(level, pos, MobSpawnType.COMMAND);
		boolean there = spawned != null && spawned.isAddedToWorld();
		if (spawned != null) spawned.discard();
		if (entered) return "a pig spawned though its spawn was cancelled";
		return there ? null : "no pig spawned though nothing stopped it";
	}

	private static @Nullable String placements(ServerLevel level, BlockPos pos) {
		if (!allows(level, EntityType.PIG, pos)) return "a pig may not be put on grass though nothing forbids it";
		noPigs = true;
		if (allows(level, EntityType.PIG, pos)) return "a pig may be put on grass though the mod's added rule forbids it";
		if (allows(level, Walker.TYPE.get(), pos)) return "the mod's mob may be put though its own rule says no";
		walkers = true;
		return allows(level, Walker.TYPE.get(), pos) ? null : "the mod's mob may not be put though its own rule says yes";
	}

	private static boolean allows(ServerLevel level, EntityType<?> type, BlockPos pos) {
		return SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.SPAWNER, pos, level.random);
	}
}
