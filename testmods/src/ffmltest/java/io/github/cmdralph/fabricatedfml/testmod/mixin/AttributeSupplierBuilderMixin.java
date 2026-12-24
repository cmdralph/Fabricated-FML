package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.Builders;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An injection into a method that NeoForge adds and that can't be generated for Fabric. */
@Mixin(AttributeSupplier.Builder.class)
abstract class AttributeSupplierBuilderMixin {
	@Inject(method = "combine", at = @At("TAIL"))
	private void ffmltest$combined(AttributeSupplier.Builder other, CallbackInfo info) {
		Builders.combined = other;
	}
}
