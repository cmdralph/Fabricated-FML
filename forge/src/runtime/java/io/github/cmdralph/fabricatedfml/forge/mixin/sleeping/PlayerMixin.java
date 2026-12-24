package io.github.cmdralph.fabricatedfml.forge.mixin.sleeping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.Sleeping;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whether a sleeping player may stay asleep at this time. */
@Mixin(value = Player.class, priority = 1100)
abstract class PlayerMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isDay()Z"))
	private boolean ffml$sleepingTime(Level level, Operation<Boolean> original) {
		Player self = (Player) (Object) this;
		return Sleeping.day(self, self.getSleepingPos(), original.call(level));
	}
}
