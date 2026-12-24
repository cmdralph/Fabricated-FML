package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Field;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A pot made with suppliers, as NeoForge's mods make them. NeoForge leaves the game's own field empty, which Fabric mods read. */
final class SuppliedCheck {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(OnFabric.ID);
	private static final DeferredBlock<Block> PLANT = BLOCKS.registerSimpleBlock("plant", () -> BlockBehaviour.Properties.of().noLootTable());
	private static final DeferredBlock<FlowerPotBlock> POT = BLOCKS.registerBlock("potted_plant",
			properties -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, PLANT, properties.noLootTable()));

	private SuppliedCheck() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> started());
	}

	private static void started() {
		try {
			Field potted = FlowerPotBlock.class.getDeclaredField("potted");
			potted.setAccessible(true);
			Object plant = potted.get(POT.get());
			OnFabric.report("supplied", plant == PLANT.get() ? null : "the game's field for the plant in a mod's pot has " + plant);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
}
