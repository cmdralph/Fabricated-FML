package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.brewing.BrewingRecipeRegistry;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.brewing.PotionBrewEvent;
import net.minecraftforge.event.furnace.FurnaceFuelBurnTimeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** A brewing recipe of the mod's and its events, what a stack of its item leaves behind, and what burns how long. */
final class BrewCheck {
	private static final int BREWING_TICKS = 420;
	private static final int PEAT_BURNS = 777;
	private static final int WICK_BURNS = 555;

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	private static final RegistryObject<Item> MASH = ITEMS.register("mash", () -> new Item(new Item.Properties()));
	/** Leaves a stick behind when it is used up. */
	private static final RegistryObject<Item> YEAST = ITEMS.register("yeast",
			() -> new Item(new Item.Properties().craftRemainder(Items.STICK)));
	private static final RegistryObject<Item> ALE = ITEMS.register("ale", () -> new Item(new Item.Properties()));
	private static final RegistryObject<Item> FLAGON = ITEMS.register("flagon", Flagon::new);
	private static final RegistryObject<Item> PEAT = ITEMS.register("peat", Peat::new);
	private static final RegistryObject<Item> WICK = ITEMS.register("wick", () -> new Item(new Item.Properties()));

	private static volatile boolean running;
	private static volatile boolean refused;
	private static int brewed;

	private BrewCheck() {
	}

	/** Leaves itself, one time more used, which only the stack can tell. */
	private static final class Flagon extends Item {
		Flagon() {
			super(new Item.Properties().stacksTo(1));
		}

		@Override
		public boolean hasCraftingRemainingItem(ItemStack stack) {
			return true;
		}

		@Override
		public ItemStack getCraftingRemainingItem(ItemStack stack) {
			ItemStack used = stack.copy();
			used.getOrCreateTag().putInt("uses", used.getOrCreateTag().getInt("uses") + 1);
			return used;
		}
	}

	/** Burns anywhere but in a blast furnace. */
	private static final class Peat extends Item {
		Peat() {
			super(new Item.Properties());
		}

		@Override
		public int getBurnTime(ItemStack stack, @Nullable RecipeType<?> type) {
			return type == RecipeType.BLASTING ? 0 : PEAT_BURNS;
		}
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class,
				event -> event.enqueueWork(() -> BrewingRecipeRegistry.addRecipe(Ingredient.of(MASH.get()),
						Ingredient.of(YEAST.get()), new ItemStack(ALE.get()))));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PotionBrewEvent.Pre.class, event -> {
			if (running && refused) event.setCanceled(true);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PotionBrewEvent.Post.class, event -> {
			if (running) brewed++;
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, FurnaceFuelBurnTimeEvent.class, event -> {
			if (WICK.isPresent() && event.getItemStack().is(WICK.get())) event.setBurnTime(WICK_BURNS);
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		running = true;
		try {
			Checks.run("brewing", level, () -> brewing(level, pos));
			Checks.run("remainder", level, () -> remainder(level, pos));
			Checks.run("fuel", level, () -> fuel(level, pos));
		} finally {
			running = false;
			refused = false;
			Players.clear(level, pos);
		}
	}

	private static @Nullable String brewing(ServerLevel level, BlockPos pos) {
		level.setBlockAndUpdate(pos, Blocks.BREWING_STAND.defaultBlockState());
		if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) return "there is no brewing stand";
		try {
			stand.setItem(0, new ItemStack(MASH.get()));
			stand.setItem(3, new ItemStack(YEAST.get()));
			stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
			refused = true;
			brew(level, pos, stand);
			if (!stand.getItem(0).is(MASH.get()) || !stand.getItem(3).is(YEAST.get())) {
				return "a brew that PotionBrewEvent.Pre cancelled left " + stand.getItem(0) + " and " + stand.getItem(3);
			}
			refused = false;
			brewed = 0; // Forge posts PotionBrewEvent.Post for a cancelled brew too, if the listener left the stacks alone
			brew(level, pos, stand);
			if (!stand.getItem(0).is(ALE.get())) return "the mod's recipe brewed " + stand.getItem(0);
			if (brewed != 1) return "PotionBrewEvent.Post came " + brewed + " times for one brew";
			return stand.getItem(3).is(Items.STICK) ? null : "the last of an ingredient left " + stand.getItem(3);
		} finally {
			stand.clearContent();
		}
	}

	private static void brew(ServerLevel level, BlockPos pos, BrewingStandBlockEntity stand) {
		for (int i = 0; i < BREWING_TICKS; i++) {
			BrewingStandBlockEntity.serverTick(level, pos, level.getBlockState(pos), stand);
		}
	}

	/** Crafts at a table, as a player does who takes the result. */
	private static @Nullable String remainder(ServerLevel level, BlockPos pos) {
		FakePlayer player = Players.fake(level, "crafter");
		CraftingMenu menu = new CraftingMenu(1, player.getInventory(), ContainerLevelAccess.create(level, pos));
		menu.getSlot(1).set(new ItemStack(FLAGON.get()));
		ItemStack result = menu.getSlot(0).getItem().copy();
		if (!result.is(Items.PAPER)) return "the recipe of the mod's flagon gives " + result;
		menu.getSlot(0).onTake(player, result);
		ItemStack left = menu.getSlot(1).getItem();
		return left.is(FLAGON.get()) && left.getTag() != null && left.getTag().getInt("uses") == 1 ? null
				: "crafting with the flagon left " + left + " " + left.getTag();
	}

	private static @Nullable String fuel(ServerLevel level, BlockPos pos) {
		int coal = burns(level, pos, new ItemStack(Items.COAL));
		int peat = burns(level, pos, new ItemStack(PEAT.get()));
		int wick = burns(level, pos, new ItemStack(WICK.get()));
		if (!takes(level, pos, Blocks.FURNACE, true) || !takes(level, pos, Blocks.BLAST_FURNACE, false)) {
			return "a fuel that burns anywhere but in a blast furnace isn't taken so";
		}
		return coal == 1600 && peat == PEAT_BURNS && wick == WICK_BURNS ? null
				: "a furnace burns coal for " + coal + " ticks, an item that says " + PEAT_BURNS + " for " + peat
						+ " and one the event gives " + WICK_BURNS + " for " + wick;
	}

	/** Whether a furnace and its screen's slot both take the fuel, or both don't. */
	private static boolean takes(ServerLevel level, BlockPos pos, Block block, boolean wanted) {
		ItemStack fuel = new ItemStack(PEAT.get());
		level.setBlockAndUpdate(pos, block.defaultBlockState());
		FakePlayer player = Players.fake(level, "stoker");
		return level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace && furnace.canPlaceItem(1, fuel) == wanted
				&& furnace.createMenu(0, player.getInventory(), player).getSlot(1).mayPlace(fuel) == wanted;
	}

	/** How long a new furnace burns a fuel it lights, to smelt sand. */
	private static int burns(ServerLevel level, BlockPos pos, ItemStack fuel) {
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
		if (!(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace)) return -1;
		furnace.setItem(0, new ItemStack(Items.SAND));
		furnace.setItem(1, fuel);
		AbstractFurnaceBlockEntity.serverTick(level, pos, level.getBlockState(pos), furnace);
		int burns = furnace.saveWithoutMetadata().getInt("BurnTime");
		furnace.clearContent();
		return burns;
	}
}
