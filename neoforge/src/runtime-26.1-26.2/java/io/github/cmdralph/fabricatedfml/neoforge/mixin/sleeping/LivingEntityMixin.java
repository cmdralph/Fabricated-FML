package io.github.cmdralph.fabricatedfml.neoforge.mixin.sleeping;

import java.lang.invoke.MethodType;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.Overrides;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A mod's block is a bed where NeoForge's {@code isBed} says so, is told of its sleeper by {@code setBedOccupied} and says
 * which way it faces. The priority puts these inside Fabric API's events for beds of its own mods.
 */
@Mixin(value = LivingEntity.class, priority = 900)
abstract class LivingEntityMixin {
	@Unique
	private static final Overrides FFML$OWN_OCCUPIED = new Overrides(IBlockExtension.class, "setBedOccupied",
			MethodType.methodType(void.class, BlockState.class, Level.class, BlockPos.class, LivingEntity.class, boolean.class));

	@WrapOperation(method = {"startSleeping", "lambda$stopSleeping$0"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getBlock()Lnet/minecraft/world/level/block/Block;"))
	private Block ffml$isBed(BlockState state, Operation<Block> original, @Local(argsOnly = true) BlockPos pos) {
		Block block = original.call(state);
		LivingEntity self = (LivingEntity) (Object) this;
		boolean bed = state.isBed(self.level(), pos, self);

		if (bed == block instanceof BedBlock) {
			return block;
		}

		// The game only asks what kind of block this is.
		return bed ? BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("red_bed")) : Blocks.AIR;
	}

	@WrapOperation(method = {"startSleeping", "lambda$stopSleeping$0"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;setValue(Lnet/minecraft/world/level/block/state/properties/Property;Ljava/lang/Comparable;)Ljava/lang/Object;"))
	private Object ffml$occupiedIfItCan(BlockState state, Property<?> occupied, Comparable<?> value, Operation<Object> original) {
		return state.hasProperty(occupied) ? original.call(state, occupied, value) : state;
	}

	@WrapOperation(method = "startSleeping", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean ffml$occupy(Level level, BlockPos pos, BlockState occupied, int flags, Operation<Boolean> original) {
		return ffml$told(level, pos, true) || original.call(level, pos, occupied, flags);
	}

	@WrapOperation(method = "lambda$stopSleeping$0", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean ffml$vacate(Level level, BlockPos pos, BlockState vacated, int flags, Operation<Boolean> original) {
		return ffml$told(level, pos, false) || original.call(level, pos, vacated, flags);
	}

	/** Whether the block at the position has its own way of being occupied, which then ran. */
	@Unique
	private boolean ffml$told(Level level, BlockPos pos, boolean occupied) {
		BlockState state = level.getBlockState(pos);

		if (!FFML$OWN_OCCUPIED.get(state.getBlock().getClass())) {
			return false;
		}

		state.setBedOccupied(level, pos, (LivingEntity) (Object) this, occupied);
		return true;
	}

	@WrapOperation(method = "getBedOrientation", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/BedBlock;getBedOrientation(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Direction;"))
	private @Nullable Direction ffml$facing(BlockGetter level, BlockPos pos, Operation<Direction> original) {
		LivingEntity self = (LivingEntity) (Object) this;
		BlockState state = self.level().getBlockState(pos);
		return state.isBed(level, pos, self) ? state.getBedDirection(self.level(), pos) : null;
	}
}
