package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.CrossbowItem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Monsters shoot with a mod's crossbow as with the game's. */
@Mixin(RangedCrossbowAttackGoal.class)
abstract class RangedCrossbowAttackGoalMixin {
	@Shadow @Final private Monster mob;

	@ModifyExpressionValue(method = "isHoldingCrossbow", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/monster/Monster;isHolding(Lnet/minecraft/world/item/Item;)Z"))
	private boolean ffml$holdsAny(boolean holds) {
		return holds || mob.isHolding(stack -> stack.getItem() instanceof CrossbowItem);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;"
			+ "getWeaponHoldingHand(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/Item;)Lnet/minecraft/world/InteractionHand;"))
	private InteractionHand ffml$handOfAny(InteractionHand hand) {
		return hand == InteractionHand.MAIN_HAND ? hand : ProjectileUtil.getWeaponHoldingHand(mob, item -> item instanceof CrossbowItem);
	}
}
