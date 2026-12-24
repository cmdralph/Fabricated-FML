package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's goal keeps any {@code Mob}, in a field beside the game's, which its constructor for monsters leaves empty.
 * Other mods' mixins read the game's.
 */
@Mixin(value = RangedBowAttackGoal.class, priority = 500)
abstract class RangedBowAttackGoalMixin {
	@Shadow @Final @Mutable private Monster mob;

	@Inject(method = "<init>(Lnet/minecraft/world/entity/monster/Monster;DIF)V", at = @At("RETURN"))
	private void ffml$keepMonster(Monster mob, double speedModifier, int attackIntervalMin, float attackRadius, CallbackInfo info) {
		this.mob = mob;
	}
}
