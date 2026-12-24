package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Droppers, as hoppers do, put into Forge's item handlers only where they find no container, so that the sides of a Fabric
 * mod's container are kept. Fabric's storages follow, where Forge has no handler either.
 */
@Mixin(DropperBlock.class)
abstract class DropperBlockMixin {
	@Inject(method = "dispenseFrom", cancellable = true, at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getContainerAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/Container;"))
	private void ffml$insert(ServerLevel level, BlockPos pos, CallbackInfo info, @Local DispenserBlockEntity dropper,
			@Local int slot, @Local ItemStack stack, @Local Container container) {
		if (container == null && !VanillaInventoryCodeHooks.dropperInsertHook(level, pos, dropper, slot, stack)) {
			info.cancel();
		}
	}
}
