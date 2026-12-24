package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The method Forge adds for drawing a model with its data in one layer. */
@Mixin(ModelBlockRenderer.class)
public interface TesselateInvoker {
	@Invoker(value = "tesselateBlock", remap = false)
	void ffml$tesselate(BlockAndTintGetter level, BakedModel model, BlockState state, BlockPos pos, PoseStack pose,
			VertexConsumer consumer, boolean cull, RandomSource random, long seed, int overlay, ModelData data, RenderType layer);
}
