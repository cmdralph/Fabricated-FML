package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** What a client asks of mods as it starts, each thing once, and a block that the mod gives no layer to be drawn in. */
final class SetupCheck {
	private static int stages;
	private static int providers;

	private SetupCheck() {
	}

	@SuppressWarnings("removal") // Forge would have models say their layers; mods still set them this way, and read them
	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.RegisterStageEvent.class, event -> {
			stages++;
			// Forge takes a render type once, so that a client that asked twice would not start.
			event.register(FfmlTest.id("stage"), RenderType.lines());
		});
		modBus.addListener(EventPriority.NORMAL, false, RegisterParticleProvidersEvent.class, event -> providers++);
		modBus.addListener(EventPriority.NORMAL, false, FMLClientSetupEvent.class,
				event -> event.enqueueWork(() -> ItemBlockRenderTypes.setRenderLayer(Blocks.DRIED_KELP_BLOCK, layer -> false)));
		ClientChecks.atEnd("posted", () -> stages == 1 && providers == 1 ? null
				: "the level's stages were asked for " + stages + " times and the particle providers " + providers);
		ClientChecks.atEnd("nolayer", () -> {
			ChunkRenderTypeSet layers = ItemBlockRenderTypes.getRenderLayers(Blocks.DRIED_KELP_BLOCK.defaultBlockState());
			return layers.isEmpty() ? null : "a block given no layer is drawn in " + layers.asList();
		});
	}
}
