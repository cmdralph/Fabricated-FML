package io.github.cmdralph.fabricatedfml.neoforge.mixin.sleeping;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import io.github.cmdralph.fabricatedfml.neoforge.SleepAttempt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The parts of {@code startSleepInBed} that {@link SleepAttempt} answers. The priority puts these around Fabric API's own
 * changes, so that its events don't hear of the checks a second time.
 */
@Mixin(value = ServerPlayer.class, priority = 1100)
abstract class ServerPlayerMixin {
	@Inject(method = "startSleepInBed", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;startSleepInBed"),
			cancellable = true)
	private void ffml$ask(CallbackInfoReturnable<Either<Player.BedSleepingProblem, Unit>> cir, @Local(argsOnly = true) BlockPos pos) {
		Either<Player.BedSleepingProblem, Unit> refused = SleepAttempt.beforeSleep((ServerPlayer) (Object) this, pos);

		if (refused != null) {
			cir.setReturnValue(refused);
		}
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;"))
	private Comparable<?> ffml$facing(BlockState state, Property<?> facing, Operation<Comparable<?>> original) {
		if (!state.hasProperty(facing)) {
			SleepAttempt.answerChecks();
			return Direction.NORTH; // no check that is left looks at it
		}

		return original.call(state, facing);
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isSleeping()Z"))
	private boolean ffml$awake(ServerPlayer player, Operation<Boolean> original) {
		return !SleepAttempt.checksAnswered() && original.call(player);
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isAlive()Z"))
	private boolean ffml$alive(ServerPlayer player, Operation<Boolean> original) {
		return SleepAttempt.checksAnswered() || original.call(player);
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/attribute/BedRule;canSleep(Lnet/minecraft/world/level/Level;)Z"))
	private boolean ffml$rule(BedRule rule, Level level, Operation<Boolean> original) {
		return SleepAttempt.checksAnswered() || original.call(rule, level);
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerPlayer;bedInRange(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
	private boolean ffml$inRange(ServerPlayer player, BlockPos pos, Direction facing, Operation<Boolean> original) {
		return SleepAttempt.checksAnswered() || original.call(player, pos, facing);
	}

	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerPlayer;bedBlocked(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
	private boolean ffml$blocked(ServerPlayer player, BlockPos pos, Direction facing, Operation<Boolean> original) {
		return !SleepAttempt.checksAnswered() && original.call(player, pos, facing);
	}

	/** The game asks this only to skip the look for monsters. */
	@WrapOperation(method = "startSleepInBed", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isCreative()Z"))
	private boolean ffml$monsters(ServerPlayer player, Operation<Boolean> original) {
		return SleepAttempt.checksAnswered() || original.call(player);
	}

	/** The first run has set the spawn point where the game would. */
	@WrapWithCondition(method = "startSleepInBed", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerPlayer;setRespawnPosition(Lnet/minecraft/server/level/ServerPlayer$RespawnConfig;Z)V"))
	private boolean ffml$spawnPoint(ServerPlayer player, ServerPlayer.RespawnConfig config, boolean tell) {
		return !SleepAttempt.checksAnswered();
	}
}
