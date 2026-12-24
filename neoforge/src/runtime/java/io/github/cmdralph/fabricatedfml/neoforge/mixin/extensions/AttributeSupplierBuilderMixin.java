package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.common.collect.ImmutableMap;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricatedfml.neoforge.AttributeCopier;

/** Attributes can be combined with those of another builder. The map stays the game's, which Fabric mods add to. */
@Mixin(value = AttributeSupplier.Builder.class, priority = 500)
abstract class AttributeSupplierBuilderMixin implements AttributeCopier {
	@Shadow
	@Final
	private ImmutableMap.Builder<Holder<Attribute>, AttributeInstance> builder;
	@Shadow
	private boolean instanceFrozen;

	@Override
	public void ffml$copy(AttributeSupplier attributes) {
		builder.putAll(((AttributeSupplierAccess) attributes).ffml$instances());
	}

	public void combine(AttributeSupplier.Builder other) {
		builder.putAll(((AttributeSupplierBuilderMixin) (Object) other).builder.buildKeepingLast());
		((AttributeSupplier.Builder) (Object) this).others.add(other);
	}

	public boolean hasAttribute(Holder<Attribute> attribute) {
		return builder.buildKeepingLast().containsKey(attribute);
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void ffml$freezeOthers(CallbackInfoReturnable<AttributeSupplier> info) {
		for (AttributeSupplier.Builder other : ((AttributeSupplier.Builder) (Object) this).others) ((AttributeSupplierBuilderMixin) (Object) other).instanceFrozen = true;
	}
}
