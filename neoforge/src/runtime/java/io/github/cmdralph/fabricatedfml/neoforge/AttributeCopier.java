package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.world.entity.ai.attributes.AttributeSupplier;

/** A builder of attributes that starts with those of another entity type. */
public interface AttributeCopier {
	void ffml$copy(AttributeSupplier attributes);
}
