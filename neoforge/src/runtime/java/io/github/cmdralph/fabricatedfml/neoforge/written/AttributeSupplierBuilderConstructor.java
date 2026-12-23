package io.github.cmdralph.fabricatedfml.neoforge.written;

import net.minecraft.world.entity.ai.attributes.AttributeSupplier;

import io.github.cmdralph.fabricatedfml.neoforge.AttributeCopier;

abstract class AttributeSupplierBuilderConstructor extends AttributeSupplier.Builder {
	public AttributeSupplierBuilderConstructor(AttributeSupplier attributes) {
		super();
		((AttributeCopier) this).ffml$copy(attributes);
	}
}
