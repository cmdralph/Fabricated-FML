package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricatedfml.neoforge.AttributeCopier;
import io.github.cmdralph.fabricatedfml.neoforge.MapBuilder;

/**
 * NeoForge has a map that can be asked and changed in the place of the game's builder of one, under the same name.
 * Fabric's mods add to the game's, so both are there, told apart by their types, and the game's fills NeoForge's.
 */
@Mixin(value = AttributeSupplier.Builder.class, priority = 500)
abstract class AttributeSupplierBuilderMixin implements AttributeCopier {
	private final Map<Holder<Attribute>, AttributeInstance> builder = new LinkedHashMap<>();
	@Shadow
	private boolean instanceFrozen;

	@Inject(method = "<init>()V", at = @At("RETURN"))
	private void ffml$fill(CallbackInfo info) {
		((AttributeSupplierBuilderAccess) this).ffml$setBuilder(new MapBuilder<>(builder));
	}

	@Override
	public void ffml$copy(AttributeSupplier attributes) {
		builder.putAll(((AttributeSupplierAccess) attributes).ffml$instances());
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void ffml$freezeOthers(CallbackInfoReturnable<AttributeSupplier> info) {
		for (AttributeSupplier.Builder other : ((AttributeSupplier.Builder) (Object) this).others) ((AttributeSupplierBuilderMixin) (Object) other).instanceFrozen = true;
	}
}
