package io.github.cmdralph.fabricatedfml.neoforge.mixin.fluiddrawing;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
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
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge asks a block beside a fluid whether it hides the fluid's face and whether the fluid draws its overlay on it.
 * The game's method stays, for Fabric API's changes to it; a block that answers as the game would is left to both.
 */
@Mixin(FluidRenderer.class)
abstract class FluidRendererMixin {
	@Unique
	private static final String FACE = "Lnet/minecraft/client/renderer/block/FluidRenderer;shouldRenderFace(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)Z";

	// One for each face in the game's order: a single one for all would make objects for the five blocks each time.
	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE", ordinal = 0, target = FACE))
	private boolean fabricatedFml$down(boolean shown, @Local(argsOnly = true) FluidState fluid, @Local(argsOnly = true) BlockState self,
			@Local(name = "blockStateDown") BlockState beside) {
		return fabricatedFml$face(shown, fluid, self, Direction.DOWN, beside);
	}

	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE", ordinal = 1, target = FACE))
	private boolean fabricatedFml$north(boolean shown, @Local(argsOnly = true) FluidState fluid, @Local(argsOnly = true) BlockState self,
			@Local(name = "blockStateNorth") BlockState beside) {
		return fabricatedFml$face(shown, fluid, self, Direction.NORTH, beside);
	}

	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE", ordinal = 2, target = FACE))
	private boolean fabricatedFml$south(boolean shown, @Local(argsOnly = true) FluidState fluid, @Local(argsOnly = true) BlockState self,
			@Local(name = "blockStateSouth") BlockState beside) {
		return fabricatedFml$face(shown, fluid, self, Direction.SOUTH, beside);
	}

	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE", ordinal = 3, target = FACE))
	private boolean fabricatedFml$west(boolean shown, @Local(argsOnly = true) FluidState fluid, @Local(argsOnly = true) BlockState self,
			@Local(name = "blockStateWest") BlockState beside) {
		return fabricatedFml$face(shown, fluid, self, Direction.WEST, beside);
	}

	@ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE", ordinal = 4, target = FACE))
	private boolean fabricatedFml$east(boolean shown, @Local(argsOnly = true) FluidState fluid, @Local(argsOnly = true) BlockState self,
			@Local(name = "blockStateEast") BlockState beside) {
		return fabricatedFml$face(shown, fluid, self, Direction.EAST, beside);
	}

	/** @param shown what the game says, which hides a face towards the same fluid; the block there may say otherwise */
	@Unique
	private static boolean fabricatedFml$face(boolean shown, FluidState fluid, BlockState self, Direction side, BlockState beside) {
		if (beside.shouldHideAdjacentFluidFace(side.getOpposite(), fluid)) {
			return false;
		}
		return shown || FluidRenderer.shouldRenderFace(fluid, self, side, Fluids.EMPTY.defaultFluidState());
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
