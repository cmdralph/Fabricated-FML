package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Two blocks whose models ask for the cutout layer, which a client wraps as Fabric mods wrap models: the pane's one model,
 * and of the sheet's two states only the model of the lit one, which is not its default.
 */
final class DrawnBlocks {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, OnFabric.ID);

	static final RegistryObject<Block> PANE = BLOCKS.register("pane", DrawnBlocks::glass);
	static final RegistryObject<Block> SHEET = BLOCKS.register("sheet", () -> new RedstoneLampBlock(properties()));

	private DrawnBlocks() {
	}

	private static Block glass() {
		return new Block(properties());
	}

	private static BlockBehaviour.Properties properties() {
		return BlockBehaviour.Properties.of().noOcclusion().noLootTable();
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
	}
}
