package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hoppers move items in and out of Forge's item handlers where they find no container and Fabric's transfer API finds no
 * storage. A block's own container comes first, so that the sides of a Fabric mod's container are kept, which Forge's
 * handler for any container does not know. The priority puts this after Fabric's injections at the same places.
 */
@Mixin(value = HopperBlockEntity.class, priority = 1100)
abstract class HopperBlockEntityMixin {
	@Inject(method = "ejectItems(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/Container;)Z",
			cancellable = true, at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getAttachedContainer(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/Container;"))
	private static void ffml$insert(Level level, BlockPos pos, BlockState state, Container hopper,
			CallbackInfoReturnable<Boolean> info, @Local(ordinal = 1) Container container) {
		if (container == null && VanillaInventoryCodeHooks.insertHook((HopperBlockEntity) hopper)) {
			info.setReturnValue(true);
		}
	}

	@Inject(method = "suckInItems", cancellable = true, at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getSourceContainer(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Lnet/minecraft/world/Container;"))
	private static void ffml$extract(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> info,
			@Local(ordinal = 0) Container container) {
		if (container != null) {
			return;
		}

		Boolean moved = VanillaInventoryCodeHooks.extractHook(level, hopper);

		if (moved != null) {
			info.setReturnValue(moved);
		}
	}
}
