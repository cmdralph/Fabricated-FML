package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.List;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import org.jspecify.annotations.Nullable;

/**
 * A NeoForge model of the block being broken, asked about that block where it is: what it draws by, model data too, is
 * in the render state, which NeoForge passes as the level. Fabric API's renderer asks with an empty one.
 */
public record BreakingModel(DynamicBlockStateModel model, BlockBreakingRenderState state) implements BlockStateModel {
	@Override
	public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
		model.collectParts(state, state.blockPos(), state.blockState(), random, parts);
	}

	@Override
	public int materialFlags() {
		return model.materialFlags(state, state.blockPos(), state.blockState());
	}

	@Override
	public Material.Baked particleMaterial() {
		return model.particleMaterial();
	}

	/** Fabric API and NeoForge both give a model this one and the next, and Java needs them named. */
	@Override
	public Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState blockState) {
		return model.particleMaterial(level, pos, blockState);
	}

	@Override
	public @Nullable Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState blockState, RandomSource random) {
		return model.createGeometryKey(level, pos, blockState, random);
	}
}
