package io.github.cmdralph.fabricatedfml.harness.net;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.Map;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What a server does for a Fabric mod: whether eyes are under water, and which levels tick, those a mod adds included. */
final class ServerChecks {
	private static final Logger LOGGER = LoggerFactory.getLogger("ffml-harness-net");
	/** High above the ground, where nothing else is. */
	private static final int HEIGHT = 200;
	/** For how many ticks it is counted how often the two levels tick. */
	private static final int COUNTED = 3;

	private static int serverTicks;
	private static ServerLevel added;
	private static int addedTicks;
	private static ServerLevel gone;
	private static int goneTicks;

	private ServerChecks() {
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			eyes(server);
			// Before the first tick, from which on the platform would keep a list of the levels it found in the map.
			added = map(server).remove(Level.NETHER);
		});
		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			if (level == added) addedTicks++;
			if (level == gone) goneTicks++;
		});
		ServerTickEvents.END_SERVER_TICK.register(ServerChecks::levels);
	}

	@SuppressWarnings("deprecation") // From 26.4 on the game asks by the fluid, but mods may still ask by its tag.
	private static void eyes(MinecraftServer server) {
		ServerLevel level = server.overworld();
		// Away from the chunk's edge: the game looks at no fluids where a chunk beside them isn't loaded.
		BlockPos pos = level.getChunkAt(level.getRespawnData().pos()).getPos().getMiddleBlockPosition(HEIGHT);
		BlockState before = level.getBlockState(pos);
		level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
		Entity pig = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig")).create(level, EntitySpawnReason.COMMAND);
		pig.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		pig.baseTick();
		LOGGER.info("HARNESS eyes under water are {}", pig.isEyeInFluid(FluidTags.WATER) ? "in water" : "dry");
		level.setBlockAndUpdate(pos, before);
	}

	/**
	 * Mods that make dimensions while the server runs change its map of levels. The Nether stands in for one that is added
	 * after the first tick, and the End for one that is taken out.
	 */
	private static void levels(MinecraftServer server) {
		Map<ResourceKey<Level>, ServerLevel> levels = map(server);
		if (++serverTicks == 1) {
			levels.put(Level.NETHER, added);
			gone = levels.remove(Level.END);
			goneTicks = 0;
		} else if (serverTicks == 1 + COUNTED) {
			levels.put(Level.END, gone);
			LOGGER.info("HARNESS a level out of the server's map ticked {} times", goneTicks);
			LOGGER.info("HARNESS a level in the server's map ticked {} times", addedTicks);
		}
	}

	/** By its type, as the field has another name on each platform. */
	@SuppressWarnings("unchecked")
	private static Map<ResourceKey<Level>, ServerLevel> map(MinecraftServer server) {
		try {
			for (Field field : MinecraftServer.class.getDeclaredFields()) {
				if (field.getGenericType() instanceof ParameterizedType type && type.getRawType() == Map.class
						&& type.getActualTypeArguments()[1] == ServerLevel.class) {
					field.setAccessible(true);
					return (Map<ResourceKey<Level>, ServerLevel>) field.get(server);
				}
			}
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
		throw new IllegalStateException("The server has no map of its levels");
	}
}
