package io.github.cmdralph.fabricatedfml.forge.mixin.sleeping;

import java.util.Optional;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import io.github.cmdralph.fabricatedfml.forge.Sleeping;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Forge's two events about lying down, in the method that stays the game's for Fabric API's. */
@Mixin(value = ServerPlayer.class, priority = 1100)
abstract class ServerPlayerMixin {
	@Inject(method = "startSleepInBed", at = @At("HEAD"), cancellable = true)
	private void ffml$askForge(BlockPos pos, CallbackInfoReturnable<Either<Player.BedSleepingProblem, Unit>> info) {
		Player.BedSleepingProblem problem = ForgeEventFactory.onPlayerSleepInBed((ServerPlayer) (Object) this, Optional.of(pos));

		if (problem != null) {
			info.setReturnValue(Either.left(problem));
		}
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isDay()Z"))
	private boolean ffml$sleepingTime(Level level, Operation<Boolean> original, @Local(argsOnly = true) BlockPos pos) {
		return Sleeping.day((ServerPlayer) (Object) this, Optional.of(pos), original.call(level));
	}
}
