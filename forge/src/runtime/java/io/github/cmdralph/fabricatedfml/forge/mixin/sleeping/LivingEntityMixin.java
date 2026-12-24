package io.github.cmdralph.fabricatedfml.forge.mixin.sleeping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;

/**
 * A mod's block may be a bed and keep track of who is in it by itself: Forge's methods in going to sleep and waking up,
 * which stay the game's for Fabric API's events.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class LivingEntityMixin {
	@WrapOperation(method = {"startSleeping", "lambda$stopSleeping$9"}, constant = @Constant(classValue = BedBlock.class))
	private boolean ffml$isBed(Object block, Operation<Boolean> original, @Local BlockState state, @Local(argsOnly = true) BlockPos pos) {
		LivingEntity self = (LivingEntity) (Object) this;
		return state.isBed(self.level(), pos, self);
	}

	/** The game marks the bed as taken on a state it has read before, which a mod's bed may have no mark on. */
	@WrapOperation(method = {"startSleeping", "lambda$stopSleeping$9"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;setValue(Lnet/minecraft/world/level/block/state/properties/Property;Ljava/lang/Comparable;)Ljava/lang/Object;"))
	private Object ffml$mark(BlockState state, Property<?> property, Comparable<?> value, Operation<Object> original) {
		return state.hasProperty(property) ? original.call(state, property, value) : state;
	}

	@WrapOperation(method = "startSleeping", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean ffml$occupy(Level level, BlockPos pos, BlockState taken, int flags, Operation<Boolean> original) {
		return ffml$setOccupied(level, pos, true) || original.call(level, pos, taken, flags);
	}

	@WrapOperation(method = "lambda$stopSleeping$9", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean ffml$vacate(Level level, BlockPos pos, BlockState free, int flags, Operation<Boolean> original) {
		return ffml$setOccupied(level, pos, false) || original.call(level, pos, free, flags);
	}

	/**
	 * Fabric API's listeners first, then the block's own method. Where the block there is no bed to itself, Fabric API has
	 * let the entity sleep on it, and the rest is Fabric API's.
	 */
	@Unique
	private boolean ffml$setOccupied(Level level, BlockPos pos, boolean occupied) {
		LivingEntity self = (LivingEntity) (Object) this;
		BlockState there = level.getBlockState(pos);

		if (!there.isBed(level, pos, self)) {
			return false;
		}

		if (!EntitySleepEvents.SET_BED_OCCUPATION_STATE.invoker().setBedOccupationState(self, pos, there, occupied)) {
			there.setBedOccupied(level, pos, self, occupied);
		}

		return true;
	}
}
