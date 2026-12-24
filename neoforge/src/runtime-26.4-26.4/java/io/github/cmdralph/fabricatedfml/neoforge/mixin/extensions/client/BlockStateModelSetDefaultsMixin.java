package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModelSet;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** As {@link BlockStateModelDefaultsMixin}, for the set of all of them. Before 26.4 NeoForge has the method in the class itself. */
@Mixin(BlockStateModelSet.class)
abstract class BlockStateModelSetDefaultsMixin implements FabricBlockStateModelSet {
	@Override
	public Material.Baked getParticleMaterial(BlockState state, BlockAndTintGetter level, BlockPos pos) {
		return FabricBlockStateModelSet.super.getParticleMaterial(state, level, pos);
	}
}
