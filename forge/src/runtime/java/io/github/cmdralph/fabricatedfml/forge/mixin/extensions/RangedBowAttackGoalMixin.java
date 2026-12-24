package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge's field takes any mob, and is another than the game's, for monsters, which Fabric mods read. */
@Mixin(value = RangedBowAttackGoal.class, priority = 500)
abstract class RangedBowAttackGoalMixin {
	@Shadow
	@Final
	@Mutable
	private Monster mob;

	// Named in Intermediary: Forge's constructor is in no mapping.
	@Inject(method = "<init>(Lnet/minecraft/class_1308;DIF)V", at = @At("TAIL"), remap = false)
	private void ffml$monster(Mob any, double speed, int interval, float radius, CallbackInfo ci) {
		if (any instanceof Monster monster) mob = monster;
	}
}
