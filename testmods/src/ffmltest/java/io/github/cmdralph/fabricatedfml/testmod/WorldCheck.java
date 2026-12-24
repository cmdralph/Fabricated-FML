package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.world.PieceBeardifierModifier;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.brewing.PotionBrewEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jspecify.annotations.Nullable;

/** What a mod has to say about anvils, enchantments, brewing, containers and chunks, as NeoForge lets it. */
final class WorldCheck {
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FfmlTest.ID);
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	private static final DeferredItem<Sharpenable> SHARPENABLE = ITEMS.registerItem("sharpenable", Sharpenable::new);
	private static final DeferredItem<Crumbling> CRUMBLING = ITEMS.registerItem("crumbling", Crumbling::new);
	/** Air to the game, but not one of the blocks NeoForge lets a chunk forget. */
	private static final DeferredBlock<Block> VEIL = BLOCKS.registerSimpleBlock("veil", () -> BlockBehaviour.Properties.of().air());
	private static final int BREWING_TICKS = 420;

	private static boolean running;
	private static boolean refuseBrewing;
	private static int brewed;

	private WorldCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		BLOCKS.register(modBus);
		NeoForge.EVENT_BUS.addListener(AnvilUpdateEvent.class, event -> {
			if (running && event.getLeft().is(FfmlTest.TOKEN.get())) {
				event.setOutput(new ItemStack(Items.DIAMOND));
				event.setXpCost(3);
			}
		});
		NeoForge.EVENT_BUS.addListener(PotionBrewEvent.Pre.class, event -> {
			if (running && refuseBrewing) event.setCanceled(true);
		});
		NeoForge.EVENT_BUS.addListener(PotionBrewEvent.Post.class, event -> {
			if (running) brewed++;
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		FakePlayer player = new FakePlayer(level, Players.profile("smith"));
		player.setGameMode(GameType.SURVIVAL);
		player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
		running = true;

		try {
			Checks.run("anvil", level, () -> anvil(level, pos, player));
			Checks.run("enchant", level, () -> enchant(level, player));
			Checks.run("brewing", level, () -> brewing(level, pos));
			Checks.run("remainder", level, () -> remainder());
			Checks.run("containers", level, () -> containers(level, pos));
			Checks.run("chunk", level, () -> chunk(level, pos));
			Checks.run("structure", level, () -> structure(level, pos));
			Checks.run("wrapped", level, () -> wrapped(level));
			Checks.run("states", level, WorldCheck::states);
			Checks.run("rails", level, () -> activates(Blocks.ACTIVATOR_RAIL) && !activates(Blocks.POWERED_RAIL) ? null
					: "activator rail: " + activates(Blocks.ACTIVATOR_RAIL) + ", powered rail: " + activates(Blocks.POWERED_RAIL));
		} finally {
			running = false;
			Players.clear(level, pos);
		}
	}

	private static @Nullable String states() {
		for (Block block : BuiltInRegistries.BLOCK) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				if (Block.stateById(Block.getId(state)) != state) return state + " has the number " + Block.getId(state);
			}
		}
		return null;
	}

	private static boolean activates(Block rail) {
		return ((PoweredRailBlock) rail).isActivatorRail();
	}

	private static Holder<Enchantment> sharpness(ServerLevel level) {
		return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
	}

	private static int sharpened(ServerLevel level, ItemStack stack) {
		return stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).getLevel(sharpness(level));
	}

	private static @Nullable String anvil(ServerLevel level, BlockPos pos, ServerPlayer player) {
		ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
		book.enchant(sharpness(level), 1);
		ItemStack result = combine(level, pos, player, new ItemStack(SHARPENABLE.get()), book.copy());

		if (sharpened(level, result) != 1) return "an anvil gave " + result + " for a mod's item that takes sharpness, and its book";
		result = combine(level, pos, player, new ItemStack(Items.STICK), book.copy());
		if (!result.isEmpty()) return "an anvil gave " + result + " for a stick and a book of sharpness";
		result = combine(level, pos, player, new ItemStack(FfmlTest.TOKEN.get()), book);
		return result.is(Items.DIAMOND) ? null : "AnvilUpdateEvent asked for a diamond and the anvil gave " + result;
	}

	private static ItemStack combine(ServerLevel level, BlockPos pos, ServerPlayer player, ItemStack left, ItemStack right) {
		AnvilMenu menu = new AnvilMenu(1, player.getInventory(), ContainerLevelAccess.create(level, pos));
		menu.getSlot(0).set(left);
		menu.getSlot(1).set(right);
		return menu.getSlot(2).getItem().copy();
	}

	private static @Nullable String enchant(ServerLevel level, ServerPlayer player) {
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(SHARPENABLE.get()));
		command(level, player);
		if (sharpened(level, player.getMainHandItem()) != 1) return "/enchant left a mod's item that takes sharpness without it";
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
		command(level, player);
		if (sharpened(level, player.getMainHandItem()) != 0) return "/enchant sharpened a stick";

		var function = EnchantRandomlyFunction.randomEnchantment().withEnchantment(sharpness(level)).build();
		LootContext context = new LootContext.Builder(new LootParams.Builder(level).create(LootContextParamSets.EMPTY))
				.create(Optional.empty());
		ItemStack looted = function.apply(new ItemStack(SHARPENABLE.get()), context);
		if (sharpened(level, looted) == 0) return "loot didn't enchant a mod's item that takes sharpness";
		looted = function.apply(new ItemStack(Items.STICK), context);
		return sharpened(level, looted) == 0 ? null : "loot sharpened a stick";
	}

	private static void command(ServerLevel level, ServerPlayer player) {
		var source = level.getServer().createCommandSourceStack().withSuppressedOutput().withEntity(player);
		level.getServer().getCommands().performPrefixedCommand(source, "enchant @s minecraft:sharpness");
	}

	private static @Nullable String brewing(ServerLevel level, BlockPos pos) {
		refuseBrewing = true;
		BrewingStandBlockEntity stand = brew(level, pos, PotionContents.createItemStack(Items.POTION, Potions.WATER), Items.NETHER_WART);
		if (!stand.getItem(3).is(Items.NETHER_WART)) return "a stand brewed though PotionBrewEvent.Pre was cancelled";
		refuseBrewing = false;
		brewed = 0;
		stand = brew(level, pos, PotionContents.createItemStack(Items.POTION, Potions.WATER), Items.NETHER_WART);
		PotionContents contents = stand.getItem(0).get(DataComponents.POTION_CONTENTS);
		if (contents == null || !contents.is(Potions.AWKWARD)) return "a stand brewed " + contents + " from water and nether wart";
		if (brewed != 1) return "PotionBrewEvent.Post came " + brewed + " times for one brew";
		stand = brew(level, pos, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.AWKWARD), Items.DRAGON_BREATH);
		ItemStack left = stand.getItem(3);
		stand.clearContent();
		return left.is(Items.GLASS_BOTTLE) ? null : "brewing with the last dragon breath left " + left;
	}

	/** A new stand with fuel, one bottle and one ingredient, ticked for longer than a brew takes. */
	private static BrewingStandBlockEntity brew(ServerLevel level, BlockPos pos, ItemStack bottle, Item ingredient) {
		place(level, pos, Blocks.BREWING_STAND);
		BrewingStandBlockEntity stand = (BrewingStandBlockEntity) level.getBlockEntity(pos);
		stand.setItem(0, bottle);
		stand.setItem(3, new ItemStack(ingredient));
		stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));

		for (int i = 0; i < BREWING_TICKS; i++) {
			BrewingStandBlockEntity.serverTick(level, pos, level.getBlockState(pos), stand);
		}

		return stand;
	}

	/** A block where no other was, so that nothing of an earlier one stays. */
	private static void place(ServerLevel level, BlockPos pos, Block block) {
		if (level.getBlockEntity(pos) instanceof Clearable container) {
			container.clearContent();
		}

		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		level.setBlockAndUpdate(pos, block.defaultBlockState());
	}

	private static @Nullable String remainder() {
		var input = CraftingInput.of(1, 1, List.of(new ItemStack(CRUMBLING.get())));
		ItemStack left = CraftingRecipe.defaultCraftingReminder(input).get(0);
		return left.is(Items.STICK) ? null : "crafting left " + left + " of a mod's item whose stack says it leaves a stick";
	}

	private static @Nullable String containers(ServerLevel level, BlockPos pos) {
		int[] asked = new int[2];
		var simple = new SimpleContainer(1) {
			@Override
			public void setItem(int slot, ItemStack stack, boolean insideTransaction) {
				asked[0]++;
				super.setItem(slot, stack, insideTransaction);
			}
		};
		simple.setItem(0, new ItemStack(Items.STICK));
		if (asked[0] != 1 || !simple.getItem(0).is(Items.STICK)) return "a mod's container was asked " + asked[0] + " times to set a slot";
		var barrel = new BarrelBlockEntity(pos, Blocks.BARREL.defaultBlockState()) {
			@Override
			public void setItem(int slot, ItemStack stack, boolean insideTransaction) {
				asked[1]++;
				super.setItem(slot, stack, insideTransaction);
			}
		};
		barrel.setItem(0, new ItemStack(Items.STICK));
		if (asked[1] != 1 || !barrel.getItem(0).is(Items.STICK)) return "a mod's barrel was asked " + asked[1] + " times to set a slot";

		String problem = undone(level, pos, Blocks.FURNACE, Items.RAW_IRON);
		if (problem == null) problem = undone(level, pos, Blocks.JUKEBOX, Items.MUSIC_DISC_CAT);
		return problem != null ? problem : undone(level, pos, Blocks.CHISELED_BOOKSHELF, Items.BOOK);
	}

	/** Null if an insert that is given up leaves the block as it was. */
	private static @Nullable String undone(ServerLevel level, BlockPos pos, Block block, Item item) {
		place(level, pos, block);
		var before = level.getBlockState(pos);
		ResourceHandler<ItemResource> handler = level.getCapability(Capabilities.Item.BLOCK, pos, null);
		if (handler == null) return "no item handler for " + block;

		try (Transaction transaction = Transaction.openRoot()) {
			if (handler.insert(0, ItemResource.of(item), 1, transaction) != 1) return block + " took no " + item;
		}

		if (handler.getAmountAsInt(0) != 0) return "after a given up insert, " + block + " holds " + handler.getResource(0);
		return level.getBlockState(pos) == before ? null : "a given up insert changed " + block + " to " + level.getBlockState(pos);
	}

	private static @Nullable String chunk(ServerLevel level, BlockPos pos) {
		place(level, pos, Blocks.BARREL);
		LevelChunk chunk = level.getChunkAt(pos);
		BlockEntity removed = chunk.getBlockEntity(pos);
		removed.setRemoved();
		BlockEntity again = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
		if (again == null || again == removed || again.isRemoved()) return "a chunk answered " + again + " for a removed block entity";

		BlockPos low = pos.below(64);
		LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(low.getY()));
		if (!section.hasOnlyAir()) return "the section at " + low + " was not empty to begin with";
		int x = low.getX() & 15;
		int y = low.getY() & 15;
		int z = low.getZ() & 15;
		// Into the section itself: a chunk puts no air of any kind into a section that holds only air.
		section.setBlockState(x, y, z, VEIL.get().defaultBlockState());
		boolean counted = !section.hasOnlyAir();
		section.recalcBlockCounts();
		boolean recounted = !section.hasOnlyAir();
		section.setBlockState(x, y, z, Blocks.AIR.defaultBlockState());
		return counted && recounted ? null : "a section with a mod's air block in it says it holds only air: when set "
				+ !counted + ", when counted anew " + !recounted;
	}

	private static @Nullable String structure(ServerLevel level, BlockPos pos) {
		Structure village = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.VILLAGE_PLAINS).value();
		if (flat(level, pos, village, TerrainAdjustment.BEARD_THIN)) return "a piece that asks for a beard got none";
		return flat(level, pos, village, TerrainAdjustment.NONE) ? null : "a piece that asks for no beard got one";
	}

	/** Whether the terrain of a chunk is left flat around one piece of a mod's in a structure. */
	private static boolean flat(ServerLevel level, BlockPos pos, Structure structure, TerrainAdjustment adjustment) {
		LevelChunk chunk = level.getChunkAt(pos);
		ChunkPos at = chunk.getPos();
		StructurePiece piece = new Mound(new BoundingBox(pos), adjustment);
		var starts = Map.copyOf(chunk.getAllStarts());
		var references = Map.copyOf(chunk.getAllReferences());
		chunk.setStartForStructure(structure, new StructureStart(structure, at, 1, new PiecesContainer(List.of(piece))));
		chunk.addReferenceForStructure(structure, at.pack());

		try {
			return Beardifier.forStructuresInChunk(level.structureManager(), at) == Beardifier.EMPTY;
		} finally {
			chunk.setAllStarts(starts);
			chunk.setAllReferences(references);
		}
	}

	private static @Nullable String wrapped(ServerLevel level) {
		var advancements = level.getServer().getAdvancements();
		if (advancements.get(Identifier.fromNamespaceAndPath(FfmlTest.ID, "wrapped")) == null) {
			return "an advancement held in neoforge:value wasn't read";
		}
		return advancements.get(Identifier.fromNamespaceAndPath(FfmlTest.ID, "wrapped_off")) == null ? null
				: "an advancement was read though its condition never holds";
	}

	/** Takes sharpness, as no tag says. */
	private static final class Sharpenable extends Item {
		Sharpenable(Item.Properties properties) {
			super(properties.stacksTo(1));
		}

		@Override
		public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
			return enchantment.is(Enchantments.SHARPNESS);
		}
	}

	private static final class Crumbling extends Item {
		Crumbling(Item.Properties properties) {
			super(properties);
		}

		@Override
		public @Nullable ItemStackTemplate getCraftingRemainder(ItemInstance instance) {
			return new ItemStackTemplate(Items.STICK);
		}
	}

	/** A piece that says itself how the terrain fits around it. The methods NeoForge names differently stand side by side. */
	private static final class Mound extends StructurePiece implements PieceBeardifierModifier {
		private final TerrainAdjustment adjustment;

		Mound(BoundingBox box, TerrainAdjustment adjustment) {
			super(StructurePieceType.NETHER_FOSSIL, 0, box);
			this.adjustment = adjustment;
		}

		@Override
		public BoundingBox getBeardifierBox() {
			return getBoundingBox();
		}

		@Override
		public TerrainAdjustment getTerrainAdjustment() {
			return adjustment;
		}

		@SuppressWarnings("removal") // 26.2 still asks for it by this name alone
		public int getGroundLevelDelta() {
			return 0;
		}

		public int getBeardifierGroundLevelDelta() {
			return 0;
		}

		@Override
		protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
		}

		@Override
		public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator, RandomSource random,
				BoundingBox box, ChunkPos chunk, BlockPos pivot) {
		}
	}
}
