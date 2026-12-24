package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import java.util.Map;
import java.util.function.Supplier;

import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DeferredRegister.class)
public interface DeferredRegisterAccess<T> {
	@Accessor("entries")
	Map<DeferredHolder<T, ? extends T>, Supplier<? extends T>> ffml$entries();
}
