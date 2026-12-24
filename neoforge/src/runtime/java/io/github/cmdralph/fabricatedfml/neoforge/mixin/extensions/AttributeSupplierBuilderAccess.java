package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.common.collect.ImmutableMap;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's own builder, beside which NeoForge's map has the same name. */
@Mixin(AttributeSupplier.Builder.class)
interface AttributeSupplierBuilderAccess {
	@Mutable
	@Accessor("builder")
	void ffml$setBuilder(ImmutableMap.Builder<Holder<Attribute>, AttributeInstance> builder);
}
