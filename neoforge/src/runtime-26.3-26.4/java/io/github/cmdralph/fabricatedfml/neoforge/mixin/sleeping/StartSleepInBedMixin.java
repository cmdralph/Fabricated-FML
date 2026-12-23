package io.github.cmdralph.fabricatedfml.neoforge.mixin.sleeping;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Either;
import io.github.cmdralph.fabricatedfml.neoforge.SleepAttempt;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** Lets {@link SleepAttempt} run the method again. */
@Mixin(ServerPlayer.class)
abstract class StartSleepInBedMixin {
	@WrapMethod(method = "startSleepInBed")
	private Either<Player.BedSleepingProblem, Unit> ffml$askMods(AbstractBedBlock bed, BlockState state, BedRule rule, BlockPos pos,
			Operation<Either<Player.BedSleepingProblem, Unit>> original) {
		return SleepAttempt.around((ServerPlayer) (Object) this, pos, () -> original.call(bed, state, rule, pos));
	}
}
