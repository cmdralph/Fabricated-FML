package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.HashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.neoforge.ProvidersByNumber;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge has its table of particle providers in the place of the game's, under the same names. Fabric's mods need the
 * game's, so both are there, told apart by their types, and the game's shows NeoForge's. The priority puts this after
 * Fabric API's mixin, which numbers the table it finds anew for each server and may only find the one that is left here.
 */
@Mixin(value = ParticleResources.class, priority = 1100)
abstract class ParticleResourcesMixin {
	private Map<Identifier, ParticleProvider<?>> providers;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void ffml$byName(CallbackInfo info) {
		var game = (ParticleResourcesAccess) this;
		providers = new HashMap<>();
		var byNumber = new ProvidersByNumber(providers);
		byNumber.putAll(game.ffml$providers());
		game.ffml$setProviders(byNumber);
	}

	public Map<Identifier, ParticleProvider<?>> getProviders() {
		return providers;
	}
}
