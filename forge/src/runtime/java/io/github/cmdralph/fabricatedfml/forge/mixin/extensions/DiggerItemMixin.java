package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.fabricmc.fabric.api.mininglevel.v1.MiningLevelManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge's tools ask their tier by a copy of the game's rule in the method that knows the stack, which a Fabric mod's tool
 * and Fabric API's mining levels are not in. The method without the stack has Forge's tier rule as well, so it answers. The
 * priority lets a mod's mixin change what is added here.
 *
 * <p>Forge's version of that method returns for a sorted tier before Fabric API's mixin asks for the block's mining level,
 * so it is asked again.
 */
@Mixin(value = DiggerItem.class, priority = 900)
abstract class DiggerItemMixin {
	public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) {
		return ((Item) (Object) this).isCorrectToolForDrops(state);
	}

	@ModifyReturnValue(method = "isCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z", at = @At("RETURN"))
	private boolean ffml$miningLevel(boolean correct, BlockState state) {
		if (!correct) {
			return false;
		}

		int required = MiningLevelManager.getRequiredMiningLevel(state);

		if (required <= ((TieredItem) (Object) this).getTier().getLevel()) {
			return true;
		}

		// Up to diamond the game's own tags say so, and those a sorted tier answers by its place, not by its level.
		return required <= Tiers.DIAMOND.getLevel() && (state.is(BlockTags.NEEDS_DIAMOND_TOOL)
				|| state.is(BlockTags.NEEDS_IRON_TOOL) || state.is(BlockTags.NEEDS_STONE_TOOL));
	}
}
