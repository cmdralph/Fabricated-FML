package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge notes the block that {@code dropsLike} names and asks it for its table only when the new block needs one. The game
 * writes the table into its field at once, which Fabric API copies with a block's settings, and which a later call replaces.
 */
@Mixin(BlockBehaviour.Properties.class)
abstract class BlockPropertiesMixin {
	@Shadow
	ResourceLocation drops;

	@Inject(method = "dropsLike", at = @At("TAIL"))
	private void ffml$tableNow(Block block, CallbackInfoReturnable<BlockBehaviour.Properties> info) {
		drops = ffml$tableOf(block);
	}

	/**
	 * Null where only Forge can tell it, later: for a block that isn't registered yet, or that takes its table from such a one.
	 * Forge's registries aren't asked, as the game's own blocks come before them.
	 */
	@Unique
	private static ResourceLocation ffml$tableOf(Block block) {
		BlockBehaviourAccess source = (BlockBehaviourAccess) block;
		ResourceLocation table = source.ffml$drops();
		if (table != null || ((BlockPropertiesAccess) source.ffml$properties()).ffml$lootTableSupplier() != null) return table;
		return BuiltInRegistries.BLOCK.getResourceKey(block).map(key -> key.location().withPrefix("blocks/")).orElse(null);
	}
}
