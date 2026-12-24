package io.github.cmdralph.fabricatedfml.onfabric;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.furnace.FurnaceFuelBurnTimeEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A fuel added the way a Fabric mod adds one, by Fabric API's registry, which Forge's furnaces have to know of, and fuels as
 * Forge mods have them, which a Fabric mod that asks the registry has to be told of.
 */
final class FuelCheck {
	private static final String REGISTRY = "net.fabricmc.fabric.api.registry.FuelRegistry";
	private static final int BURN_TICKS = 400;
	private static final int OWN_TICKS = 333;
	private static final int EVENT_TICKS = 555;
	private static final int SET_TICKS = 444;
	private static final String SETTING = "ember_ticks";

	private static @Nullable Item tinder;
	private static @Nullable Item ember;
	private static @Nullable Item wick;
	/** As a mod keeps a setting, and the file it is from. */
	private static int emberTicks = OWN_TICKS;
	private static @Nullable ModConfig settings;
	/** How often a listener was asked about the wick. */
	private static int asked;

	private FuelCheck() {
	}

	static void register(FMLJavaModLoadingContext context) {
		ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
		ForgeConfigSpec.IntValue ticks = builder.defineInRange(SETTING, OWN_TICKS, 0, Integer.MAX_VALUE);
		context.registerConfig(ModConfig.Type.COMMON, builder.build());
		IEventBus modBus = context.getModEventBus();
		modBus.addListener(EventPriority.NORMAL, false, ModConfigEvent.class, event -> {
			settings = event.getConfig();
			emberTicks = ticks.get();
		});
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			event.register(Registries.ITEM, id("tinder"), () -> tinder = new Item(new Item.Properties()));
			event.register(Registries.ITEM, id("wick"), () -> wick = new Item(new Item.Properties()));
			event.register(Registries.ITEM, id("ember"), () -> ember = new Item(new Item.Properties()) {
				@Override
				public int getBurnTime(ItemStack stack, @Nullable RecipeType<?> type) {
					return emberTicks;
				}
			});
		});
		modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class,
				event -> event.enqueueWork(() -> FabricApi.call(REGISTRY, registry(), "add", tinder, BURN_TICKS)));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, FurnaceFuelBurnTimeEvent.class, event -> {
			if (!event.getItemStack().is(wick)) return;
			asked++;
			event.setBurnTime(EVENT_TICKS);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	private static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(OnFabric.ID, path);
	}

	private static Object registry() {
		return FabricApi.constant(REGISTRY, "INSTANCE");
	}

	private static void started() {
		int burns = ForgeHooks.getBurnTime(new ItemStack(tinder), RecipeType.SMELTING);
		OnFabric.report("fuel", burns == BURN_TICKS ? null : "an item added to FuelRegistry burns for " + burns);
		String problem = wrong(tinder, BURN_TICKS);
		if (problem == null) problem = wrong(ember, OWN_TICKS);
		if (problem == null) problem = wrong(wick, EVENT_TICKS);
		if (problem == null) problem = wrong(Items.STONE, null);
		if (problem == null) problem = askedAnew();
		if (problem == null) problem = setAnew();
		OnFabric.report("told-fuel", problem);
	}

	/** The registry keeps an answer, as mods ask it often, until something is added. */
	private static @Nullable String askedAnew() {
		int before = asked;
		wrong(wick, EVENT_TICKS);
		if (asked != before) return "FuelRegistry posts Forge's event each time it is asked";
		FabricApi.call(REGISTRY, registry(), "add", tinder, BURN_TICKS);
		String problem = wrong(wick, EVENT_TICKS);
		return problem != null || asked == before + 1 ? problem : "FuelRegistry asked " + (asked - before) + " times after a change";
	}

	/** A setting that changes as the server runs. */
	private static @Nullable String setAnew() {
		settings.acceptSyncedConfig((SETTING + " = " + SET_TICKS).getBytes(StandardCharsets.UTF_8));
		return emberTicks == SET_TICKS ? wrong(ember, SET_TICKS) : "the setting is " + emberTicks;
	}

	private static @Nullable String wrong(Item item, @Nullable Integer expected) {
		Object told = FabricApi.call(REGISTRY, registry(), "get", item);
		return Objects.equals(told, expected) ? null : "FuelRegistry says " + told + " for " + item;
	}
}
