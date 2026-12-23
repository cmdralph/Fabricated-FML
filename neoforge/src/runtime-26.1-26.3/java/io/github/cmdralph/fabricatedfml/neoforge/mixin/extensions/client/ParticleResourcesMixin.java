package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.Map;

import io.github.cmdralph.fabricatedfml.neoforge.ProvidersByName;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge has its table of particle providers in the place of the game's, under the same names. Fabric API needs the
 * game's, so both are there, told apart by their types.
 */
@Mixin(ParticleResources.class)
abstract class ParticleResourcesMixin {
	private Map<Identifier, ParticleProvider<?>> providers;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void ffml$byName(CallbackInfo info) {
		providers = new ProvidersByName(((ParticleResources) (Object) this).getProviders());
	}

	public Map<Identifier, ParticleProvider<?>> getProviders() {
		return providers;
	}
}
