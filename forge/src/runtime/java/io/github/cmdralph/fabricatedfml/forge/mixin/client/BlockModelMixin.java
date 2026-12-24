package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraftforge.client.model.geometry.BlockGeometryBakingContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As Forge's constructor: what a model says beyond the game's, which Forge's loading and baking read. */
@Mixin(BlockModel.class)
abstract class BlockModelMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	public BlockGeometryBakingContext customData;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$customData(CallbackInfo ci) {
		customData = new BlockGeometryBakingContext((BlockModel) (Object) this);
	}
}
