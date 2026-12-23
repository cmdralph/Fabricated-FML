package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** Fabric API and NeoForge both give block models these methods and agree on what they do; Java needs one of them named. */
@Mixin(BlockStateModel.class)
interface BlockStateModelDefaultsMixin extends FabricBlockStateModel {
	@Override
	default @Nullable Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		return FabricBlockStateModel.super.createGeometryKey(level, pos, state, random);
	}

	@Override
	default Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		return FabricBlockStateModel.super.particleMaterial(level, pos, state);
	}

	/** Fabric API's renderer asks this one for a block where it is, and NeoForge's models answer the other. */
	@Override
	default int materialFlags(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		return ((BlockStateModel) this).materialFlags(level, pos, state);
	}
}
