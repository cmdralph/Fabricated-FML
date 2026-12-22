package io.github.cmdralph.fabricatedfml.neoforge.mixin.friction;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Entities slide on the block below them: it is asked with the place and the entity. */
@Mixin({ExperienceOrb.class, ItemEntity.class})
abstract class MovingEntityMixin {
	/** Where the block is that Minecraft has just asked for, kept so that nobody makes the position twice a tick. */
	@Unique
	private BlockPos ffml$below;

	@ModifyExpressionValue(method = "tick",
			at = @At(value = "INVOKE", target = "getBlockPosBelowThatAffectsMyMovement()Lnet/minecraft/core/BlockPos;"))
	private BlockPos ffml$below(BlockPos pos) {
		ffml$below = pos;
		return pos;
	}

	@ModifyExpressionValue(method = "tick",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getFriction()F"))
	private float ffml$friction(float friction) {
		Entity entity = (Entity) (Object) this;
		return entity.level().getBlockState(ffml$below).getFriction(entity.level(), ffml$below, entity);
	}
}
