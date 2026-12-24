package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = RegistryObject.class, remap = false)
public interface RegistryObjectAccess {
	/** Looks the object up in the registry. */
	@Invoker("updateReference")
	void ffml$bind(ResourceLocation registry);
}
