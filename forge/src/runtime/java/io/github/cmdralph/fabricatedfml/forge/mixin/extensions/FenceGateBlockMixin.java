package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's gate keeps two sounds in place of the kind of wood, which Fabric mods read. One that a mod makes of two sounds is
 * oak to them.
 */
@Mixin(value = FenceGateBlock.class, priority = 500)
abstract class FenceGateBlockMixin {
	@Shadow
	@Final
	@Mutable
	private WoodType type;

	// Named in Intermediary: Forge's constructor is in no mapping. The game's hands over to it.
	@Inject(method = "<init>(Lnet/minecraft/class_4970$class_2251;Lnet/minecraft/class_3414;Lnet/minecraft/class_3414;)V", at = @At("TAIL"),
			remap = false)
	private void ffml$anyType(BlockBehaviour.Properties properties, SoundEvent open, SoundEvent close, CallbackInfo ci) {
		type = WoodType.OAK;
	}

	@Inject(method = "<init>(Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
			+ "Lnet/minecraft/world/level/block/state/properties/WoodType;)V", at = @At("TAIL"))
	private void ffml$type(BlockBehaviour.Properties properties, WoodType given, CallbackInfo ci) {
		type = given;
	}
}
