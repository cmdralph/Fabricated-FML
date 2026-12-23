package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import net.minecraft.core.Registry;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every registry of NeoForge's and of its mods is given to this event, on all versions. */
@Mixin(value = NewRegistryEvent.class, remap = false)
abstract class NewRegistryEventMixin {
	@Inject(method = "register", at = @At("HEAD"))
	private <T> void ffml$own(Registry<T> registry, CallbackInfo info) {
		OtherClients.ownRegistry(registry.key());
	}
}
