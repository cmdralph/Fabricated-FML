package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** Blocks that drop what another drops: one of the game's, and one of the mod's that is registered only after them. */
@SuppressWarnings("deprecation") // dropsLike and copy are the game's, which Forge marks for mods.
final class DropsCheck {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static @Nullable Block later;

	private static final RegistryObject<Block> EARLY = BLOCKS.register("early_drops",
			() -> new Block(BlockBehaviour.Properties.of().dropsLike(later())));
	private static final RegistryObject<Block> SUPPLIED = BLOCKS.register("supplied_drops",
			() -> new Block(BlockBehaviour.Properties.of().lootFrom(() -> DropsCheck.LATE.get())));
	private static final RegistryObject<Block> STONY = BLOCKS.register("stony_drops",
			() -> new Block(BlockBehaviour.Properties.of().dropsLike(Blocks.STONE)));
	private static final RegistryObject<Block> LATE = BLOCKS.register("late_drops", DropsCheck::later);

	private DropsCheck() {
	}

	private static Block later() {
		if (later == null) later = new Block(BlockBehaviour.Properties.of());
		return later;
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
	}

	static void check(ServerLevel level) {
		Checks.run("drops", level, () -> {
			ResourceLocation late = FfmlTest.id("blocks/late_drops");
			ResourceLocation stone = ResourceLocation.withDefaultNamespace("blocks/stone");
			ResourceLocation early = EARLY.get().getLootTable();
			ResourceLocation supplied = SUPPLIED.get().getLootTable();
			ResourceLocation stony = STONY.get().getLootTable();
			return early.equals(late) && supplied.equals(late) && LATE.get().getLootTable().equals(late) && stony.equals(stone) ? null
					: "a block that drops like a later one has the table " + early + ", one that has its loot from the later one " + supplied
							+ ", one that drops like stone " + stony;
		});
	}
}
