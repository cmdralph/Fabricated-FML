package io.github.cmdralph.fabricatedfml.forge;

import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a Fabric mod's wrapper around a model hides of a Forge model. The wrapper knows the game's methods alone: what Forge
 * asks more waits here while it hands the question on, and the layer of a model drawn through Fabric's renderer goes into
 * the game's table, which that renderer goes by.
 */
public final class WrappedModels {
	/** A question a wrapper is handing on, kept by the thread that asks it. */
	public static final class Asked {
		public Object wrapper;
		public ModelData data;
		public RenderType layer;
	}

	public static final ThreadLocal<Asked> ASKED = ThreadLocal.withInitial(Asked::new);

	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated-fml");
	/** What went into the game's table for the models of the last bake. */
	private static final Map<Block, RenderType> ADDED = new IdentityHashMap<>();

	private WrappedModels() {
	}

	/** Called once models are baked, with the game's table of the layer of each block. A block that has one there keeps it. */
	public static void layers(BlockModelShaper models, Map<Block, RenderType> table) {
		ADDED.forEach(table::remove);
		ADDED.clear();
		RandomSource random = RandomSource.create();
		for (Block block : BuiltInRegistries.BLOCK) {
			if (table.containsKey(block)) continue;
			BlockState state = block.defaultBlockState();
			BakedModel model = models.getBlockModel(state);
			if (((FabricBakedModel) model).isVanillaAdapter()) continue;
			try {
				List<RenderType> layers = model.getRenderTypes(state, random, ModelData.EMPTY).asList();
				RenderType last = layers.isEmpty() ? RenderType.solid() : layers.get(layers.size() - 1);
				if (last != RenderType.solid()) ADDED.put(block, last);
			} catch (RuntimeException e) {
				LOGGER.error("The model of {} did not say what layers it draws in", BuiltInRegistries.BLOCK.getKey(block), e);
			}
		}
		table.putAll(ADDED);
	}
}
