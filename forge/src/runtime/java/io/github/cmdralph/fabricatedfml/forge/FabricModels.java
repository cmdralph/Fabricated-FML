package io.github.cmdralph.fabricatedfml.forge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Forge draws a block with a method it adds to the block renderer, where Fabric API's renderer does not look: that one is in
 * the game's method, which Forge only keeps.
 */
public final class FabricModels {
	private FabricModels() {
	}

	/**
	 * Draws a model that Fabric API calls not vanilla by the game's method.
	 *
	 * @return whether it is another model, which is left to Forge's method
	 */
	public static boolean leaves(ModelBlockRenderer renderer, BlockAndTintGetter level, BakedModel model, BlockState state, BlockPos pos,
			PoseStack pose, VertexConsumer consumer, boolean cull, RandomSource random, long seed, int overlay) {
		if (((FabricBakedModel) model).isVanillaAdapter()) return true;
		renderer.tesselateBlock(level, model, state, pos, pose, consumer, cull, random, seed, overlay);
		return false;
	}
}
