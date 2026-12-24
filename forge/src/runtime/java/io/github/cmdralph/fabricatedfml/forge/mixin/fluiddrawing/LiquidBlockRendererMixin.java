package io.github.cmdralph.fabricatedfml.forge.mixin.fluiddrawing;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.cmdralph.fabricatedfml.forge.ForgeFluidLook;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What Forge's fluid renderer does that the game's, which stays for Fabric API's changes to it, cannot be told. */
@Mixin(LiquidBlockRenderer.class)
abstract class LiquidBlockRendererMixin {
	// Before Fabric API's reload, which hands every handler the new textures.
	@Inject(method = "setupSprites", at = @At("HEAD"))
	private void ffml$forgeFluids(CallbackInfo ci) {
		ForgeFluidLook.registerAll();
	}

	@ModifyArg(method = "vertex", index = 3, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;color(FFFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
	private float ffml$tintAlpha(float opaque) {
		return ForgeFluidLook.alpha();
	}

	/**
	 * Forge asks the block beside a flowing fluid whether the fluid draws its overlay on it. The game and Fabric API go by
	 * the block's kind, so a block of the wanted kind stands in for one that answers otherwise. A redirect, to make nothing.
	 */
	@Redirect(method = "tesselate", at = @At(value = "INVOKE", ordinal = 7,
			target = "Lnet/minecraft/world/level/BlockAndTintGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState ffml$overlayOn(BlockAndTintGetter getter, BlockPos beside, BlockAndTintGetter level, BlockPos pos,
			VertexConsumer consumer, BlockState state, FluidState fluid) {
		BlockState there = getter.getBlockState(beside);
		boolean wanted = there.shouldDisplayFluidOverlay(level, beside, fluid);
		if (wanted == (there.getBlock() instanceof HalfTransparentBlock || there.getBlock() instanceof LeavesBlock)) return there;
		return (wanted ? Blocks.GLASS : Blocks.STONE).defaultBlockState();
	}
}
