package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import java.util.function.BooleanSupplier;

import net.minecraft.client.ToggleKeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ToggleKeyMapping.class)
interface ToggleKeyMappingAccess {
	@Accessor("needsToggle")
	BooleanSupplier ffml$needsToggle();
}
