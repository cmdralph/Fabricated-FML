package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What NeoForge changes in how the player moves: a mod can change the input, fly with the creative flight attribute, and
 * go down and not sprint in a fluid of a mod as in water.
 */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	@Shadow
	public ClientInput input;

	@Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
	private void ffml$movementInput(CallbackInfo info) {
		ClientHooks.onMovementInputUpdate((LocalPlayer) (Object) this, input);
	}

	@ModifyExpressionValue(method = "aiStep", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/player/Abilities;mayfly:Z"))
	private boolean ffml$mayFly(boolean original) {
		return original || ((LocalPlayer) (Object) this).mayFly();
	}

	@ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isInWater()Z"))
	private boolean ffml$inSwimmableFluid(boolean original) {
		return original || ((LocalPlayer) (Object) this).isInSwimmableLiquid();
	}

	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;goDownInWater()V"))
	private void ffml$goDown(LocalPlayer player, Operation<Void> original) {
		Fluid fluid = player.getMaxHeightFluid(FluidTags.SWIMMABLE);
		// Fabric API lets the player go down in fluids of its own, which have no such tag.
		if (fluid == Fluids.EMPTY) {
			original.call(player);
		} else {
			player.goDownInLiquid(fluid);
		}
	}

	@ModifyExpressionValue(method = "isSprintingPossible", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isInShallowWater()Z"))
	private boolean ffml$inShallowFluid(boolean original) {
		return original || ((LocalPlayer) (Object) this).isInShallowLiquid();
	}
}
