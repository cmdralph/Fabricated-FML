package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's constructor makes every powered rail an activator rail for NeoForge, which gives this one another. */
@Mixin(Blocks.class)
abstract class BlocksMixin {
	@Shadow
	@Final
	public static Block POWERED_RAIL;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$tellRailsApart(CallbackInfo info) {
		((PoweredRailBlockAccess) POWERED_RAIL).ffml$setActivator(false);
	}
}
