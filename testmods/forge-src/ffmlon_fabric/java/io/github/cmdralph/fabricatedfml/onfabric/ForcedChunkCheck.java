package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** A chunk forced by a mod that uses nothing else of Forge's chunk manager is saved, and read again. */
final class ForcedChunkCheck {
	private static final int CHUNKS_AWAY = 40;

	private ForcedChunkCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class,
				event -> OnFabric.report("forced-chunk", problem(event.getServer().overworld())));
	}

	private static @Nullable String problem(ServerLevel level) {
		BlockPos owner = level.getSharedSpawnPos();
		int x = (owner.getX() >> 4) + CHUNKS_AWAY;
		int z = owner.getZ() >> 4;
		if (!ForgeChunkManager.forceChunk(level, OnFabric.ID, owner, x, z, true, false)) return "the chunk can't be forced";
		CompoundTag saved = level.getDataStorage().computeIfAbsent(ForcedChunksSavedData::load, ForcedChunksSavedData::new, ForcedChunksSavedData.FILE_ID)
				.save(new CompoundTag());
		ForgeChunkManager.forceChunk(level, OnFabric.ID, owner, x, z, false, false);
		if (!saved.toString().contains(OnFabric.ID)) return "it isn't saved: " + saved;
		CompoundTag again = ForcedChunksSavedData.load(saved).save(new CompoundTag());
		return again.toString().contains(OnFabric.ID) ? null : "it isn't read again: " + again;
	}
}
