package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricatedfml.neoforge.FenceGates;

/** The gate has its sounds itself. One that isn't of wood has some wood type all the same, of which nothing is used. */
@Mixin(FenceGateBlock.class)
abstract class FenceGateBlockMixin {
	public SoundEvent openSound;
	public SoundEvent closeSound;

	@WrapOperation(method = "<init>(Lnet/minecraft/world/level/block/state/properties/WoodType;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;sound"))
	private static BlockBehaviour.Properties ffml$ownSounds(BlockBehaviour.Properties properties, @Coerce Object sounds,
			Operation<BlockBehaviour.Properties> original) {
		FenceGates.Sounds own = (FenceGates.Sounds) properties;
		if (!own.ffml$keepsSounds()) return original.call(properties, sounds);
		own.ffml$keepSounds(false);
		return properties;
	}

	@Inject(method = "<init>(Lnet/minecraft/world/level/block/state/properties/WoodType;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V", at = @At("TAIL"))
	private void ffml$sounds(WoodType type, BlockBehaviour.Properties properties, CallbackInfo info) {
		openSound = type.fenceGateOpen();
		closeSound = type.fenceGateClose();
	}

	@ModifyExpressionValue(method = {"useWithoutItem", "onExplosionHit", "neighborChanged"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/properties/WoodType;fenceGateOpen()Lnet/minecraft/sounds/SoundEvent;"))
	private SoundEvent ffml$open(SoundEvent ofWood) {
		return openSound;
	}

	@ModifyExpressionValue(method = {"useWithoutItem", "onExplosionHit", "neighborChanged"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/properties/WoodType;fenceGateClose()Lnet/minecraft/sounds/SoundEvent;"))
	private SoundEvent ffml$close(SoundEvent ofWood) {
		return closeSound;
	}
}
