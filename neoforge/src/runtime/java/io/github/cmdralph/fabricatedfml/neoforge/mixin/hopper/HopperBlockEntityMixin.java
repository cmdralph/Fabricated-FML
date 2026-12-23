package io.github.cmdralph.fabricatedfml.neoforge.mixin.hopper;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.VanillaInventoryCodeHooks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hoppers move items in and out of NeoForge's item handlers where they find no container and Fabric's transfer API finds no
 * storage. The priority puts this after Fabric's injections at the same places.
 */
@Mixin(value = HopperBlockEntity.class, priority = 1100)
abstract class HopperBlockEntityMixin {
	@Shadow
	private Direction facing;

	@Inject(method = "ejectItems", cancellable = true, at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getAttachedContainer(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/HopperBlockEntity;)Lnet/minecraft/world/Container;"))
	private static void ffml$insert(Level level, BlockPos pos, HopperBlockEntity hopper, CallbackInfoReturnable<Boolean> info,
			@Local(name = "container") Container container) {
		if (container != null) {
			return;
		}

		Direction facing = ((HopperBlockEntityMixin) (Object) hopper).facing;
		BlockPos to = pos.relative(facing);
		ResourceHandler<ItemResource> handler = ffml$handler(level, to, to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5, facing.getOpposite());

		if (handler != null) {
			info.setReturnValue(VanillaInventoryCodeHooks.insertHook(hopper, handler));
		}
	}

	@Inject(method = "suckInItems", cancellable = true, at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getSourceContainer(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/Container;"))
	private static void ffml$extract(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> info,
			@Local(name = "container") Container container, @Local(name = "blockPos") BlockPos above) {
		if (container != null) {
			return;
		}

		ResourceHandler<ItemResource> handler = ffml$handler(level, above, hopper.getLevelX(), hopper.getLevelY() + 1.0, hopper.getLevelZ(), Direction.DOWN);

		if (handler != null) {
			info.setReturnValue(VanillaInventoryCodeHooks.extractHook(hopper, handler));
		}
	}

	/** The item handler of the block, or else of an entity there. */
	@Unique
	private static @Nullable ResourceHandler<ItemResource> ffml$handler(Level level, BlockPos pos, double x, double y, double z, Direction side) {
		ResourceHandler<ItemResource> block = level.getCapability(Capabilities.Item.BLOCK, pos, side);
		return block != null ? block : VanillaInventoryCodeHooks.getEntityContainerOrHandler(level, x, y, z, side).itemHandler();
	}
}
