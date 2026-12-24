package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** What a mod's item says about the enchantments it takes, at an anvil, at a table and for /enchant. */
final class WorkCheck {
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	private static final RegistryObject<Item> SHARPENABLE =
			ITEMS.register("sharpenable", () -> new Sharpenable(true));
	/** Takes sharpness, but not from a book. */
	private static final RegistryObject<Item> SEALED = ITEMS.register("sealed", () -> new Sharpenable(false));

	private static volatile boolean running;

	private WorkCheck() {
	}

	private static final class Sharpenable extends Item {
		private final boolean books;

		Sharpenable(boolean books) {
			super(new Item.Properties().stacksTo(1));
			this.books = books;
		}

		@Override
		public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
			return enchantment == Enchantments.SHARPNESS;
		}

		@Override
		public boolean isBookEnchantable(ItemStack stack, ItemStack book) {
			return books;
		}
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AnvilUpdateEvent.class, event -> {
			if (running && event.getLeft().is(FfmlTest.TOKEN.get())) {
				event.setOutput(new ItemStack(Items.DIAMOND));
				event.setCost(3);
			}
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		running = true;
		try {
			Checks.run("anvil", level, () -> anvil(level, pos, Players.fake(level, "smith")));
			Checks.run("enchant", level, () -> enchant(level, pos));
		} finally {
			running = false;
		}
	}

	private static @Nullable String anvil(ServerLevel level, BlockPos pos, FakePlayer player) {
		ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(Enchantments.SHARPNESS, 1));
		ItemStack result = combine(level, pos, player, new ItemStack(SHARPENABLE.get()), book.copy());
		if (sharpened(result) != 1) return "an anvil gave " + result + " for a mod's item that takes sharpness, and its book";
		result = combine(level, pos, player, new ItemStack(Items.STICK), book.copy());
		if (!result.isEmpty()) return "an anvil gave " + result + " for a stick and a book of sharpness";
		result = combine(level, pos, player, new ItemStack(SEALED.get()), book.copy());
		if (!result.isEmpty()) return "an anvil gave " + result + " for a mod's item that takes no book";
		result = combine(level, pos, player, new ItemStack(FfmlTest.TOKEN.get()), book);
		return result.is(Items.DIAMOND) ? null : "AnvilUpdateEvent asked for a diamond and the anvil gave " + result;
	}

	private static ItemStack combine(ServerLevel level, BlockPos pos, FakePlayer player, ItemStack left, ItemStack right) {
		AnvilMenu menu = new AnvilMenu(1, player.getInventory(), ContainerLevelAccess.create(level, pos));
		menu.getSlot(0).set(left);
		menu.getSlot(1).set(right);
		return menu.getSlot(2).getItem().copy();
	}

	private static int sharpened(ItemStack stack) {
		return stack.getEnchantmentLevel(Enchantments.SHARPNESS);
	}

	private static @Nullable String enchant(ServerLevel level, BlockPos pos) {
		if (!offered(new ItemStack(SHARPENABLE.get())) || offered(new ItemStack(Items.STICK))) {
			return "a table offers sharpness for the mod's item: " + offered(new ItemStack(SHARPENABLE.get()))
					+ ", for a stick: " + offered(new ItemStack(Items.STICK));
		}
		ItemStack looted = loot(level, new ItemStack(SHARPENABLE.get()));
		if (sharpened(looted) == 0) return "loot enchanting left a mod's item as " + looted;
		if (loot(level, new ItemStack(Items.STICK)).isEnchanted()) return "loot enchanting enchanted a stick";
		ArmorStand holder = new ArmorStand(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		level.addFreshEntity(holder);
		try {
			int item = command(level, holder, new ItemStack(SHARPENABLE.get()));
			if (item != 1 || sharpened(holder.getMainHandItem()) != 1) return "/enchant left a mod's item as it was";
			int stick = command(level, holder, new ItemStack(Items.STICK));
			return stick == 0 && sharpened(holder.getMainHandItem()) == 0 ? null : "/enchant sharpened a stick";
		} finally {
			holder.discard();
		}
	}

	/** What the loot function that enchants at random makes of a stack. */
	private static ItemStack loot(ServerLevel level, ItemStack stack) {
		LootContext context = new LootContext.Builder(
				new LootParams.Builder(level).create(LootContextParamSets.EMPTY)).create(null);
		return EnchantRandomlyFunction.randomApplicableEnchantment().build().apply(stack, context);
	}

	private static boolean offered(ItemStack stack) {
		return EnchantmentHelper.getAvailableEnchantmentResults(5, stack, false).stream()
				.anyMatch(instance -> instance.enchantment == Enchantments.SHARPNESS);
	}

	private static int command(ServerLevel level, ArmorStand holder, ItemStack held) {
		holder.setItemSlot(EquipmentSlot.MAINHAND, held);
		var source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
		return level.getServer().getCommands().performPrefixedCommand(source,
				"enchant " + holder.getStringUUID() + " minecraft:sharpness");
	}
}
