package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.registries.BaseMappedRegistry;
import net.neoforged.neoforge.registries.RegistryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The callbacks of NeoForge's registry builder. */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryMixin<T> {
	@Inject(method = "register", at = @At("RETURN"))
	private void ffml$added(ResourceKey<T> key, T value, RegistrationInfo registration, CallbackInfoReturnable<Holder.Reference<T>> info) {
		RegistryHooks.added(ffml$self(), key, value);
	}

	@Inject(method = "freeze", at = @At("TAIL"))
	private void ffml$baked(CallbackInfoReturnable<Registry<T>> info) {
		RegistryHooks.baked(ffml$self());
	}

	@SuppressWarnings("unchecked")
	private BaseMappedRegistry<T> ffml$self() {
		return (BaseMappedRegistry<T>) (Object) this;
	}
}
