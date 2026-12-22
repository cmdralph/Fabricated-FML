package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Room for the value NeoForge remembers of a model on top of the game's seven. */
@Mixin(targets = "net.minecraft.client.resources.model.ModelDiscovery$ModelWrapper")
abstract class ModelWrapperMixin {
	@ModifyConstant(method = {"<init>", "slot"}, constant = @Constant(intValue = 7), require = 2)
	private static int ffml$slots(int vanilla) {
		return vanilla + 1;
	}
}
