package io.github.cmdralph.fabricatedfml.neoforge.mixin.screeneffect;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NeoForge's event on what covers the screen (a block around the head, water, fire), which a mod can cancel, and a
 * fluid's own overlay. The method stays the game's, for Fabric API's change to it.
 */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private SpriteGetter sprites;
	@Shadow
	@Final
	private MultiBufferSource bufferSource;

	/** Where the block is that the game has just found around the player's head. */
	@Unique
	private static BlockPos fabricatedFml$blocking;

	@Inject(method = "getViewBlockingState", at = @At("RETURN"))
	private static void fabricatedFml$where(Player player, CallbackInfoReturnable<BlockState> info, @Local BlockPos.MutableBlockPos pos) {
		if (info.getReturnValue() != null) {
			fabricatedFml$blocking = pos.immutable();
		}
	}

	@WrapOperation(method = "renderScreenEffect", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;getViewBlockingState(Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState fabricatedFml$block(Player player, Operation<BlockState> original, @Local PoseStack pose) {
		BlockState state = original.call(player);
		return state == null || !ClientHooks.renderBlockOverlay(player, pose, RenderBlockScreenEffectEvent.OverlayType.BLOCK, state,
				fabricatedFml$blocking, sprites, bufferSource) ? state : null;
	}

	/** The game draws its water overlay on a yes; NeoForge asks a fluid for its own only out of water. */
	@ModifyExpressionValue(method = "renderScreenEffect", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean fabricatedFml$fluid(boolean inWater, @Local PoseStack pose) {
		if (inWater) {
			return !ClientHooks.renderWaterOverlay(minecraft.player, pose, sprites, bufferSource);
		}
		FluidType type = minecraft.player.getFluidInteraction().getFirstEyeInFluid();
		if (!type.isAir()) {
			IClientFluidTypeExtensions.of(type).renderOverlay(minecraft, pose, bufferSource);
		}
		return false;
	}

	@WrapWithCondition(method = "renderScreenEffect", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;renderFire(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"))
	private boolean fabricatedFml$fire(PoseStack pose, MultiBufferSource buffers, TextureAtlasSprite sprite) {
		return !ClientHooks.renderFireOverlay(minecraft.player, pose, sprites, buffers);
	}
}
