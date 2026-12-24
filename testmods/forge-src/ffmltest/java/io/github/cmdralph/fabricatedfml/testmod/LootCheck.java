package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.common.loot.LootModifier;
import net.minecraftforge.event.LootTableLoadEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/** What a mod does to loot: a modifier of its own that data files set up, and the event as a table is read. */
final class LootCheck {
	private static final DeferredRegister<Codec<? extends IGlobalLootModifier>> MODIFIERS =
			DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, FfmlTest.ID);

	private static final ResourceLocation ADDED_TO = FfmlTest.id("kept");
	private static final ResourceLocation DROPPED = FfmlTest.id("dropped");
	private static final Set<ResourceLocation> ASKED = ConcurrentHashMap.newKeySet();

	/** One more of an item, wherever the data file's conditions hold. */
	private static final class Extra extends LootModifier {
		static final Codec<Extra> CODEC = RecordCodecBuilder.create(instance -> codecStart(instance)
				.and(ForgeRegistries.ITEMS.getCodec().fieldOf("item").forGetter((Extra extra) -> extra.item))
				.apply(instance, Extra::new));

		private final Item item;

		Extra(LootItemCondition[] conditions, Item item) {
			super(conditions);
			this.item = item;
		}

		@Override
		protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
			loot.add(new ItemStack(item));
			return loot;
		}

		@Override
		public Codec<? extends IGlobalLootModifier> codec() {
			return CODEC;
		}
	}

	private LootCheck() {
	}

	static void register(IEventBus modBus) {
		MODIFIERS.register("extra", () -> Extra.CODEC);
		MODIFIERS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LootTableLoadEvent.class, event -> {
			ASKED.add(event.getName());
			if (event.getName().equals(ADDED_TO)) {
				event.getTable().addPool(LootPool.lootPool().name("ffmltest")
						.add(LootItem.lootTableItem(FfmlTest.TOKEN.get())).build());
			} else if (event.getName().equals(DROPPED)) {
				event.setCanceled(true);
			}
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("loot", level, () -> problem(level, pos));
	}

	private static @Nullable String problem(ServerLevel level, BlockPos pos) {
		var data = level.getServer().getLootData();
		LootTable added = data.getLootTable(ADDED_TO);
		if (!ADDED_TO.equals(added.getLootTableId())) return "the table " + ADDED_TO + " says it is " + added.getLootTableId();
		if (!ASKED.contains(DROPPED)) return "LootTableLoadEvent never came for " + DROPPED;
		if (data.getLootTable(DROPPED) != LootTable.EMPTY) return "a table is there though LootTableLoadEvent was cancelled";
		var items = added.getRandomItems(new LootParams.Builder(level).create(LootContextParamSets.EMPTY));
		if (count(items, Items.STICK) != 1 || count(items, FfmlTest.TOKEN.get()) != 1) {
			return "a table with a stick, and a pool with a token that LootTableLoadEvent added, gave " + items;
		}
		List<ItemStack> probe = Block.getDrops(FfmlTest.PROBE.get().defaultBlockState(), level, pos, null);
		if (count(probe, FfmlTest.PROBE_ITEM.get()) != 1 || count(probe, Items.DIAMOND) != 1) {
			return "the probe block should drop itself and the modifier's diamond, and dropped " + probe;
		}
		List<ItemStack> clay = Block.getDrops(Blocks.CLAY.defaultBlockState(), level, pos, null);
		return count(clay, Items.DIAMOND) == 0 ? null : "a modifier for one table also changed the drops of clay: " + clay;
	}

	private static long count(List<ItemStack> stacks, Item item) {
		return stacks.stream().filter(stack -> stack.is(item)).count();
	}
}
