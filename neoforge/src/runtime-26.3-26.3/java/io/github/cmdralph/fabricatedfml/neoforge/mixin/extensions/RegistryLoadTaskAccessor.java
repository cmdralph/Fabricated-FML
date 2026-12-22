package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.RegistryLoadTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RegistryLoadTask.class)
interface RegistryLoadTaskAccessor {
	@Accessor("registry")
	WritableRegistry<?> ffml$registry();
}
