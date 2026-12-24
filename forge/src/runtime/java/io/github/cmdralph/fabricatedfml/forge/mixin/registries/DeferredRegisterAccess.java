package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;
import java.util.function.Supplier;

import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = DeferredRegister.class, remap = false)
public interface DeferredRegisterAccess<T> {
	@Accessor("entries")
	Map<RegistryObject<T>, Supplier<? extends T>> ffml$entries();
}
