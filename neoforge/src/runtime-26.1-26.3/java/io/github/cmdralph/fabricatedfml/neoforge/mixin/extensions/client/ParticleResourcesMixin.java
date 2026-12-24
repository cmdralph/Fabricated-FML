package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.HashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.neoforge.ProvidersByNumber;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge has its table of particle providers in the place of the game's, under the same names. Fabric's mods need the
 * game's, so both are there, told apart by their types, and the game's shows NeoForge's.
 */
@Mixin(value = ParticleResources.class, priority = 500)
abstract class ParticleResourcesMixin {
	private static final int BEFORE_MODS = 900;
	private static final int AFTER_MODS = 1100;

	private Map<Identifier, ParticleProvider<?>> providers;
	private Int2ObjectMap<ParticleProvider<?>> ffml$copied;

	/** Before anything is registered, as mixins of mods expect it. */
	@Inject(method = "registerProviders", at = @At("HEAD"), order = BEFORE_MODS)
	private void ffml$byName(CallbackInfo info) {
		providers = new HashMap<>();
		((ParticleResourcesAccess) this).ffml$setProviders(new ProvidersByNumber(providers));
	}

	/** Fabric API's mixin takes the table it finds here and numbers it anew for each server, which only a copy can bear. */
	@Inject(method = "<init>", at = @At("RETURN"), order = BEFORE_MODS)
	private void ffml$aside(CallbackInfo info) {
		var game = (ParticleResourcesAccess) this;
		ffml$copied = new Int2ObjectOpenHashMap<>(game.ffml$providers());
		game.ffml$setProviders(new Int2ObjectOpenHashMap<>(ffml$copied));
	}

	/** What mods' mixins changed in the copy counts, and so does what they changed in NeoForge's table. */
	@Inject(method = "<init>", at = @At("RETURN"), order = AFTER_MODS)
	private void ffml$shown(CallbackInfo info) {
		var game = (ParticleResourcesAccess) this;
		var byNumber = new ProvidersByNumber(providers);
		var changed = game.ffml$providers();
		for (var entry : changed.int2ObjectEntrySet()) {
			if (entry.getValue() != ffml$copied.get(entry.getIntKey())) byNumber.put(entry.getIntKey(), entry.getValue());
		}
		for (var entry : ffml$copied.int2ObjectEntrySet()) {
			if (!changed.containsKey(entry.getIntKey())) byNumber.remove(entry.getIntKey(), entry.getValue());
		}
		ffml$copied = null;
		game.ffml$setProviders(byNumber);
	}

	public Map<Identifier, ParticleProvider<?>> getProviders() {
		return providers;
	}
}
