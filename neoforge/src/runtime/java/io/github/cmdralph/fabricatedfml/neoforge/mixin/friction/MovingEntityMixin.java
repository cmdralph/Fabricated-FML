package io.github.cmdralph.fabricatedfml.neoforge.mixin.friction;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Entities slide on the block below them: it is asked with the place and the entity. */
@Mixin({ExperienceOrb.class, ItemEntity.class})
abstract class MovingEntityMixin {
	@ModifyExpressionValue(method = "tick",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getFriction()F"))
	private float ffml$friction(float friction) {
		Entity entity = (Entity) (Object) this;
		BlockPos pos = entity.getBlockPosBelowThatAffectsMyMovement();
		return entity.level().getBlockState(pos).getFriction(entity.level(), pos, entity);
	}
}
