package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads only with Fabric API there, which NeoForge can't have. It names no entity event: what its item needs has to be
 * told from the methods it overrides.
 */
@Mod(OnFabric.ID)
public final class OnFabric {
	public static final String ID = "ffmlon_fabric";
	private static final Logger LOGGER = LoggerFactory.getLogger(ID);
	private static final int GIVE_UP_TICKS = 200;

	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
	private static final DeferredItem<Item> CHANGELING = ITEMS.registerItem("changeling", Changeling::new);

	private ItemEntity dropped;
	private int ticks;
	private boolean done;

	public OnFabric(IEventBus modBus) {
		ITEMS.register(modBus);
		SuppliedCheck.register(modBus);
		LatePotCheck.register(modBus);
		if (FMLEnvironment.getDist().isClient()) ClientChecks.register();
		report("dependency", ModList.get().isLoaded("fabric_api") ? null : "fabric_api isn't in the mod list");
		NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> tick(event.getServer().overworld()));
	}

	private void tick(ServerLevel level) {
		if (done) return;
		if (dropped == null) {
			NetworkCheck.check(level.getServer());
			BlockPos spawn = level.getRespawnData().pos();
			level.setChunkForced(spawn.getX() >> 4, spawn.getZ() >> 4, true);
			level.getChunk(spawn);
			dropped = new ItemEntity(level, spawn.getX() + 0.5, 250, spawn.getZ() + 0.5, new ItemStack(CHANGELING.get()));
			level.addFreshEntity(dropped);
		} else if (Changeling.replacement != null && Changeling.replacement.isAlive() && level.getEntity(Changeling.replacement.getUUID()) != null) {
			report("entity", dropped.isAlive() ? "the plain item is still there" : null);
			finish(level);
		} else if (++ticks == GIVE_UP_TICKS) {
			report("entity", "the item never got its own entity");
			finish(level);
		}
	}

	private void finish(ServerLevel level) {
		done = true;
		level.setChunkForced(dropped.getBlockX() >> 4, dropped.getBlockZ() >> 4, false);
		LOGGER.info("[{}] DONE", ID);
	}

	static void report(String check, String problem) {
		if (problem == null) LOGGER.info("[{}] PASS {}", ID, check);
		else LOGGER.error("[{}] FAIL {}: {}", ID, check, problem);
	}

	private static final class Changeling extends Item {
		private static Entity replacement;

		private Changeling(Properties properties) {
			super(properties);
		}

		@Override
		public boolean hasCustomEntity(ItemStack stack) {
			return true;
		}

		@Override
		public Entity createEntity(Level level, Entity location, ItemStack stack) {
			// Of a class of its own: NeoForge asks again for a plain item entity.
			replacement = new ItemEntity(level, location.getX(), location.getY(), location.getZ(), stack) {
			};
			return replacement;
		}
	}
}
