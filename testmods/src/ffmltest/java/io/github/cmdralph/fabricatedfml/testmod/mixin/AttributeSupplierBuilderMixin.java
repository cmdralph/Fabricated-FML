package io.github.cmdralph.fabricatedfml.testmod.mixin;

import java.util.Map;

import io.github.cmdralph.fabricatedfml.testmod.Builders;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An injection into a method that NeoForge adds, and a field that has another type in the game. */
@Mixin(AttributeSupplier.Builder.class)
abstract class AttributeSupplierBuilderMixin {
	@Shadow
	@Final
	private Map<Holder<Attribute>, AttributeInstance> builder;

	@Inject(method = "combine", at = @At("TAIL"))
	private void ffmltest$combined(AttributeSupplier.Builder other, CallbackInfo info) {
		Builders.combined = other;
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void ffmltest$without(CallbackInfoReturnable<AttributeSupplier> info) {
		if ((Object) this == Builders.shortened) {
			builder.remove(Builders.LEFT_OUT);
		}
	}
}
