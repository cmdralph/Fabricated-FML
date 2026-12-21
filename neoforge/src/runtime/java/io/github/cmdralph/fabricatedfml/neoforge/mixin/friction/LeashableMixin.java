package io.github.cmdralph.fabricatedfml.neoforge.mixin.friction;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Leashable.class)
interface LeashableMixin {
	@ModifyExpressionValue(method = "angularFriction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getFriction()F"))
	private static float ffml$friction(float friction, @Local(argsOnly = true) Entity entity) {
		BlockPos pos = entity.getBlockPosBelowThatAffectsMyMovement();
		return entity.level().getBlockState(pos).getFriction(entity.level(), pos, entity);
	}
}
