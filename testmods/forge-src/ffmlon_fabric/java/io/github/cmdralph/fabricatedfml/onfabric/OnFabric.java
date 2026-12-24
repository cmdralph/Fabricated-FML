package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads only with Fabric API there, which Forge can't have. It names no entity event: what its item needs has to be told
 * from the methods it overrides.
 */
@Mod(OnFabric.ID)
public final class OnFabric {
	public static final String ID = "ffmlon_fabric";
	private static final Logger LOGGER = LoggerFactory.getLogger(ID);
	private static final int GIVE_UP_TICKS = 200;
	/** High in the air, where nothing is in the way of the item. */
	private static final int DROP_HEIGHT = 250;

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
	private static final RegistryObject<Item> CHANGELING = ITEMS.register("changeling", () -> new Changeling(new Item.Properties()));

	private final FurnaceCheck furnace = new FurnaceCheck();
	private @Nullable ItemEntity dropped;
	private int ticks;
	private boolean itemChecked;
	private boolean done;

	public OnFabric(FMLJavaModLoadingContext context) {
		IEventBus modBus = context.getModEventBus();
		ITEMS.register(modBus);
		FuelCheck.register(context);
		FluidCheck.register(modBus);
		SuppliedCheck.register(modBus);
		NetworkCheck.register(modBus);
		DrawnBlocks.register(modBus);
		if (FMLEnvironment.dist == Dist.CLIENT) ClientChecks.register(modBus);
		LateCheck.register(modBus);
		CopiedDropsCheck.register(modBus);
		TagFolderCheck.register();
		FoodCheck.register();
		TillingCheck.register(modBus);
		BiomeCheck.register();
		LootCheck.register();
		ForcedChunkCheck.register();
		MilkCheck.register();
		report("dependency", ModList.get().isLoaded("fabric_api") ? null : "fabric_api isn't in the mod list");
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ServerTickEvent.class, this::tick);
	}

	private void tick(TickEvent.ServerTickEvent event) {
		if (event.phase != TickEvent.Phase.END || done) {
			return;
		}
		ServerLevel level = event.getServer().overworld();
		if (dropped == null) {
			NetworkCheck.check(event.getServer());
			BlockPos spawn = level.getSharedSpawnPos();
			level.setChunkForced(spawn.getX() >> 4, spawn.getZ() >> 4, true);
			level.getChunk(spawn);
			dropped = new ItemEntity(level, spawn.getX() + 0.5, DROP_HEIGHT, spawn.getZ() + 0.5, new ItemStack(CHANGELING.get()));
			level.addFreshEntity(dropped);
		} else if (!itemChecked) {
			itemChecked = checkItem(level, dropped);
		} else if (furnace.tick(level)) {
			finish(level, dropped);
		}
	}

	/** Whether the dropped item's check is over. */
	private boolean checkItem(ServerLevel level, ItemEntity item) {
		if (Changeling.replacement != null && Changeling.replacement.isAlive()
				&& level.getEntity(Changeling.replacement.getUUID()) != null) {
			report("entity", item.isAlive() ? "the plain item is still there" : null);
			return true;
		}
		if (++ticks == GIVE_UP_TICKS) {
			report("entity", "the item never got its own entity");
			return true;
		}
		return false;
	}

	private void finish(ServerLevel level, ItemEntity item) {
		done = true;
		level.setChunkForced(item.getBlockX() >> 4, item.getBlockZ() >> 4, false);
		LOGGER.info("[{}] DONE", ID);
	}

	static void report(String check, @Nullable String problem) {
		if (problem == null) {
			LOGGER.info("[{}] PASS {}", ID, check);
		} else {
			LOGGER.error("[{}] FAIL {}: {}", ID, check, problem);
		}
	}

	private static final class Changeling extends Item {
		private static @Nullable Entity replacement;

		private Changeling(Properties properties) {
			super(properties);
		}

		@Override
		public boolean hasCustomEntity(ItemStack stack) {
			return true;
		}

		@Override
		public Entity createEntity(Level level, Entity location, ItemStack stack) {
			replacement = new OwnEntity(level, location, stack);
			return replacement;
		}
	}

	/** Of a class of its own: Forge asks again for a plain item entity. */
	private static final class OwnEntity extends ItemEntity {
		private OwnEntity(Level level, Entity at, ItemStack stack) {
			super(level, at.getX(), at.getY(), at.getZ(), stack);
		}
	}
}
