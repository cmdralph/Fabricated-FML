package io.github.cmdralph.fabricatedfml.onfabric.mixin;

import io.github.cmdralph.fabricatedfml.onfabric.FluidAnswer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Looks at whether an entity is in a fluid once the game has found out, as Fabric mods do for their own fluids. */
@Mixin(Entity.class)
abstract class EntityMixin {
	@Inject(method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z", at = @At("RETURN"))
	private void ffmlon_fabric$answered(TagKey<Fluid> tag, double speed, CallbackInfoReturnable<Boolean> info) {
		FluidAnswer.last = info.getReturnValue() ? tag : null;
	}
}
