package io.github.cmdralph.fabricatedfml.forge.mixin.sleeping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A mod's bed says which way it faces. The priority puts this inside Fabric API's event, which gets the answer. */
@Mixin(value = LivingEntity.class, priority = 900)
abstract class LivingEntityDirectionMixin {
	@WrapOperation(method = "getBedOrientation", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/BedBlock;getBedOrientation(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Direction;"))
	private Direction ffml$bedDirection(BlockGetter game, BlockPos pos, Operation<Direction> original) {
		LivingEntity self = (LivingEntity) (Object) this;
		BlockState state = self.level().getBlockState(pos);
		return state.isBed(self.level(), pos, self) ? state.getBedDirection(self.level(), pos) : original.call(game, pos);
	}
}
