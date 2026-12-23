package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AttributeSupplier.class)
interface AttributeSupplierAccess {
	@Accessor("instances")
	Map<Holder<Attribute>, AttributeInstance> ffml$instances();
}
