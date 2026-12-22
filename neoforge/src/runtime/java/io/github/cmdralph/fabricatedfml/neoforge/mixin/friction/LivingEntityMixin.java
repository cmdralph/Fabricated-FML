package io.github.cmdralph.fabricatedfml.neoforge.mixin.friction;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** As {@link MovingEntityMixin}. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@ModifyExpressionValue(method = "travelInAir",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getFriction()F"))
	private float ffml$friction(float friction, @Local BlockPos pos) {
		Entity entity = (Entity) (Object) this;
		return entity.level().getBlockState(pos).getFriction(entity.level(), pos, entity);
	}
}
