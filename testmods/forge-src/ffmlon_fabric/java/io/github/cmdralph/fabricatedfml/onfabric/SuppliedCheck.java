package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * Blocks and items made with suppliers, as Forge's mods make them and as Forge's versions of the game's constructors do for
 * the game's own. Forge leaves the game's own fields empty then, which Fabric mods read.
 */
final class SuppliedCheck {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, OnFabric.ID);
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, OnFabric.ID);
	private static final int STEW_SECONDS = 7;

	private static final RegistryObject<Block> POOL = BLOCKS.register("pool", () -> new LiquidBlock(() -> Fluids.WATER, plain()));
	private static final RegistryObject<Block> STAIRS = BLOCKS.register("stairs",
			() -> new StairBlock(() -> Blocks.STONE.defaultBlockState(), plain()));
	private static final RegistryObject<Block> FLOWER = BLOCKS.register("flower",
			() -> new FlowerBlock(() -> MobEffects.GLOWING, STEW_SECONDS, plain()));
	private static final RegistryObject<Block> POT = BLOCKS.register("potted_flower",
			() -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, FLOWER, plain()));
	private static final RegistryObject<Item> BUCKET = ITEMS.register("bucket",
			() -> new BucketItem(() -> Fluids.LAVA, new Item.Properties()));
	private static final RegistryObject<Item> CAT_BUCKET = ITEMS.register("cat_bucket",
			() -> new MobBucketItem(() -> EntityType.CAT, () -> Fluids.WATER, () -> SoundEvents.CAT_AMBIENT, new Item.Properties()));
	private static final RegistryObject<Item> RECORD = ITEMS.register("record",
			() -> new RecordItem(1, () -> SoundEvents.CAT_PURR, new Item.Properties(), 20));

	private SuppliedCheck() {
	}

	private static BlockBehaviour.Properties plain() {
		return BlockBehaviour.Properties.of().noLootTable();
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	private static void started() {
		List<@Nullable String> problems = Arrays.asList(
				missing(POOL.get(), LiquidBlock.class, Fluids.WATER),
				missing(STAIRS.get(), StairBlock.class, Blocks.STONE, Blocks.STONE.defaultBlockState()),
				missing(FLOWER.get(), FlowerBlock.class, MobEffects.GLOWING),
				missing(POT.get(), FlowerPotBlock.class, FLOWER.get()),
				missing(BUCKET.get(), BucketItem.class, Fluids.LAVA),
				missing(CAT_BUCKET.get(), BucketItem.class, Fluids.WATER),
				missing(CAT_BUCKET.get(), MobBucketItem.class, EntityType.CAT, SoundEvents.CAT_AMBIENT),
				missing(RECORD.get(), RecordItem.class, SoundEvents.CAT_PURR),
				// The game's own, which Forge's versions of the game's constructors make with suppliers.
				missing(Items.COD_BUCKET, BucketItem.class, Fluids.WATER),
				missing(Items.COD_BUCKET, MobBucketItem.class, EntityType.COD, SoundEvents.BUCKET_EMPTY_FISH),
				missing(Blocks.POTTED_DANDELION, FlowerPotBlock.class, Blocks.DANDELION),
				unfiled(Blocks.DANDELION, Blocks.POTTED_DANDELION));
		int ticks = ((FlowerBlock) FLOWER.get()).getEffectDuration();
		String problem = problems.stream().filter(each -> each != null).findFirst().orElse(null);
		OnFabric.report("supplied", problem != null || ticks == STEW_SECONDS * 20 ? problem
				: "a flower for " + STEW_SECONDS + " seconds gives its effect for " + ticks + " ticks");
	}

	/** The game's map from a plant to its pot, which has another name at run time than here. */
	private static @Nullable String unfiled(Block plant, Block pot) {
		try {
			for (Field field : FlowerPotBlock.class.getDeclaredFields()) {
				if (!Modifier.isStatic(field.getModifiers()) || !Map.class.isAssignableFrom(field.getType())) continue;
				field.setAccessible(true);
				Object filed = ((Map<?, ?>) field.get(null)).get(plant);
				if (filed == pot) return null;
			}
			return "the game's map from plants to pots doesn't have " + pot + " for " + plant;
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}

	/** What none of the fields has that the game itself declares in the class. */
	private static @Nullable String missing(Object made, Class<?> game, Object... wanted) {
		try {
			for (Object each : wanted) {
				boolean found = false;
				for (Field field : game.getDeclaredFields()) {
					if (field.getType().isPrimitive() || Supplier.class.isAssignableFrom(field.getType())) continue;
					field.setAccessible(true);
					found |= field.get(made) == each;
				}
				if (!found) return made + " doesn't have " + each + " in a field of the game's";
			}
			return null;
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}
}
