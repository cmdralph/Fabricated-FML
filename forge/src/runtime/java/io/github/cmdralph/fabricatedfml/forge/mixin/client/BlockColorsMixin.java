package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.core.IdMapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's table of block colors stays the one in use, which Fabric API keeps right when the blocks' numbers change.
 * Forge's constructor fills a table of its own and leaves the game's empty. A Fabric mod's mixin at the end of the
 * constructor, as Fabric API has one, finds it filled: this one goes in before.
 */
@Mixin(value = BlockColors.class, priority = 500)
abstract class BlockColorsMixin {
	@Shadow
	@Final
	@Mutable
	private IdMapper<BlockColor> blockColors;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$gameTable(CallbackInfo ci) {
		if (blockColors == null) blockColors = new IdMapper<>(32);
	}
}
