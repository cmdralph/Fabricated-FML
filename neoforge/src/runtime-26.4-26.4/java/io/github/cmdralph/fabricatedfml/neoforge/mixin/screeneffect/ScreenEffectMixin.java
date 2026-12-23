package io.github.cmdralph.fabricatedfml.neoforge.mixin.screeneffect;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.extensions.common.IClientFluidExtensions;
import org.apache.commons.lang3.tuple.Pair;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's events on what covers the screen (a block around the head, water, fire), with which a mod can hide it or
 * draw its own, and a fluid's own overlay. The method stays the game's, for Fabric API's change to it.
 */
@Mixin(LevelExtractor.class)
abstract class ScreenEffectMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	private static Pair<BlockState, BlockPos> getViewBlockingStateAndPos(LocalPlayer player, Frustum frustum) {
		throw new AssertionError();
	}

	@WrapOperation(method = "extractPlayerState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;getViewBlockingState(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState fabricatedFml$block(LocalPlayer player, Frustum frustum, Operation<BlockState> original,
			@Local(argsOnly = true) Camera camera, @Local(argsOnly = true) PlayerRenderState render,
			@Local(ordinal = 0) float worldPartialTick, @Local(ordinal = 1) float playerPartialTick) {
		BlockState state = original.call(player, frustum);
		if (state == null) {
			return null;
		}
		// The event wants the block's position, which only NeoForge's twin of the method tells.
		Pair<BlockState, BlockPos> at = getViewBlockingStateAndPos(player, frustum);
		return at != null && ClientHooks.extractBlockScreenEffect(player, render, at.getRight(), at.getLeft(), camera,
				worldPartialTick, playerPartialTick) ? null : state;
	}

	/** The game draws its water overlay on a yes; otherwise NeoForge asks the fluid around the eyes for its own. */
	@ModifyExpressionValue(method = "extractPlayerState", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;isEyeInWater:Z"))
	private boolean fabricatedFml$fluid(boolean inWater, @Local LocalPlayer player, @Local(argsOnly = true) Camera camera,
			@Local(argsOnly = true) PlayerRenderState render, @Local(ordinal = 0) float worldPartialTick,
			@Local(ordinal = 1) float playerPartialTick) {
		if (inWater && !ClientHooks.extractWaterScreenEffect(player, render, camera, worldPartialTick, playerPartialTick)) {
			return true;
		}
		Fluid fluid = player.getFirstEyeInFluid();
		if (!fluid.defaultFluidState().isEmpty()) {
			BlockPos eyes = BlockPos.containing(player.getEyePosition());
			IClientFluidExtensions.of(fluid).extractOverlay(minecraft, player, render, eyes,
					Lightmap.getBrightness(player.level().dimensionType(), player.level().getMaxLocalRawBrightness(eyes)));
		}
		return false;
	}

	/** The method's last return is the one a first-person view reaches. */
	@Inject(method = "extractPlayerState", at = @At("TAIL"))
	private void fabricatedFml$fire(Camera camera, DeltaTracker delta, float worldPartialTick, PlayerRenderState render,
			CallbackInfo info, @Local LocalPlayer player, @Local(ordinal = 1) float playerPartialTick) {
		if (render.isOnFire) {
			ClientHooks.extractFireScreenEffect(player, render, camera, worldPartialTick, playerPartialTick);
		}
	}
}
