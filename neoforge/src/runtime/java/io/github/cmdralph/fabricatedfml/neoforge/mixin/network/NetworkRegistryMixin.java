package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.github.cmdralph.fabricatedfml.neoforge.network.FabricPayloads;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The payloads of the mods are all there once NeoForge's registry is set up. */
@Mixin(value = NetworkRegistry.class, remap = false)
abstract class NetworkRegistryMixin {
	@Inject(method = "setup", at = @At("TAIL"))
	private static void ffml$toFabric(CallbackInfo info) {
		FabricPayloads.addToFabric();
	}
}
