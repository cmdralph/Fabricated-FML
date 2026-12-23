package io.github.cmdralph.fabricatedfml.neoforge.mixin.breakreset;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The item that is breaking a block decides, as on NeoForge, whether a change of the held stack starts over. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	private BlockPos destroyBlockPos;
	@Shadow
	private ItemStack destroyingItem;

	@ModifyReturnValue(method = "sameDestroyTarget", at = @At("RETURN"))
	private boolean ffml$itemDecides(boolean same, BlockPos pos) {
		if (!pos.equals(destroyBlockPos)) return false;
		ItemStack selected = minecraft.player.getMainHandItem();
		if (!destroyingItem.shouldCauseBlockBreakReset(selected)) return true;
		// The game calls two different stacks the same only when an item asked for it through Fabric API.
		return same && !ItemStack.isSameItemSameComponents(selected, destroyingItem);
	}
}
