package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;

/**
 * A small Forge mod that proves what it does in the log: one line "[ffmltest] PASS check SIDE" for each thing that
 * worked, "[ffmltest] FAIL check: why" for each that did not.
 */
@Mod(FfmlTest.ID)
public final class FfmlTest {
	public static final String ID = "ffmltest";

	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, ID);
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);

	public static final RegistryObject<ProbeBlock> PROBE = BLOCKS.register("probe", () -> new ProbeBlock(BlockBehaviour.Properties.of()));
	public static final RegistryObject<BlockItem> PROBE_ITEM = ITEMS.register("probe", () -> new BlockItem(PROBE.get(), new Item.Properties()));
	public static final RegistryObject<Item> TOKEN = ITEMS.register("token", () -> new Item(new Item.Properties()));
	/** The registries in the order mods were asked to fill them. */
	static final List<ResourceLocation> FILLED = new ArrayList<>();

	public FfmlTest(FMLJavaModLoadingContext context) {
		IEventBus modBus = context.getModEventBus();
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> FILLED.add(event.getRegistryKey().location()));
		modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, FfmlTest::fillTab);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, JoinCheck::joined);
		LoadingCheck.register(modBus);
		EnumsCheck.register(modBus);
		ConfigCheck.register(context);
		NewRegistryCheck.register(modBus);
		CapabilityCheck.register(modBus);
		HandlerCheck.register(modBus);
		DataCheck.register(modBus);
		LootCheck.register(modBus);
		WorldGenCheck.register(modBus);
		Walker.register(modBus);
		SpawnCheck.register(modBus);
		TickCheck.register();
		BlocksCheck.register(modBus);
		MadeCheck.register(modBus);
		WorkCheck.register(modBus);
		BrewCheck.register(modBus);
		SleepCheck.register(modBus);
		LivingCheck.register();
		Oil.register(modBus);
		EventsCheck.register();
		Content.register(modBus);
		MarkedBlocks.register(modBus);
		FoodCheck.register(modBus);
		DropsCheck.register(modBus);
		Porous.register(modBus);
		TravelCheck.register();
		Net.register();
		RawCheck.register();
		MenuCheck.register(modBus);
		Carrier.register(modBus);
		SharedConfigCheck.register(context);
		if (FMLEnvironment.dist == Dist.CLIENT) ClientChecks.register(modBus);
	}

	private static void fillTab(BuildCreativeModeTabContentsEvent event) {
		if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
			event.accept(PROBE_ITEM);
			event.accept(TOKEN);
		}
	}

	static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}
}
