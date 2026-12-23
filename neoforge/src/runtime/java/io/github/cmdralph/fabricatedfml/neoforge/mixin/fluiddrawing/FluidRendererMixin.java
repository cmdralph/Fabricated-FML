package io.github.cmdralph.fabricatedfml.neoforge.mixin.fluiddrawing;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge asks a block beside a fluid whether it hides the fluid's face and whether the fluid draws its overlay on it.
 * The game's method stays, for Fabric API's changes to it; a block that answers as the game would is left to both.
 */
@Mixin(FluidRenderer.class)
abstract class FluidRendererMixin {
	@WrapOperation(method = "tesselate", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/block/FluidRenderer;shouldRenderFace(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)Z"))
	private boolean fabricatedFml$face(FluidState fluid, BlockState self, Direction side, FluidState beside, Operation<Boolean> original,
			@Local(name = "blockStateDown") BlockState down, @Local(name = "blockStateNorth") BlockState north,
			@Local(name = "blockStateSouth") BlockState south, @Local(name = "blockStateWest") BlockState west,
			@Local(name = "blockStateEast") BlockState east) {
		// No switch over the direction: javac would put a class beside the mixin, which Mixin can't load.
		BlockState neighbor = side == Direction.DOWN ? down : side == Direction.NORTH ? north
				: side == Direction.SOUTH ? south : side == Direction.WEST ? west : east;
		if (neighbor.shouldHideAdjacentFluidFace(side.getOpposite(), fluid)) {
			return false;
		}
		// The game hides a face towards the same fluid. A block that says otherwise is asked about with none beside it.
		return original.call(fluid, self, side, beside) || original.call(fluid, self, side, Fluids.EMPTY.defaultFluidState());
	}

	/** The game draws the overlay on the two kinds of block it asks about here, so one of each answer stands in. */
	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getBlock()Lnet/minecraft/world/level/block/Block;"))
	private Block fabricatedFml$overlay(Block block, @Local(argsOnly = true) BlockAndTintGetter level, @Local(argsOnly = true) BlockPos pos,
			@Local(argsOnly = true) FluidState fluid, @Local(name = "faceState") BlockState face,
			@Local(name = "faceDir") Direction side) {
		boolean wanted = face.shouldDisplayFluidOverlay(level, pos.relative(side), fluid);
		if (wanted == (block instanceof HalfTransparentBlock || block instanceof LeavesBlock)) {
			return block;
		}
		return wanted ? Blocks.GLASS : Blocks.STONE;
	}
}
