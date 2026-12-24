package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import io.github.cmdralph.fabricatedfml.forge.ProvidersByNumber;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Forge's constructor fills its own table of particle providers, by name, and leaves the game's, by number, empty. The
 * game's is a view of Forge's, so that Fabric API, which fills it, and Forge's code, which reads by name, have one table.
 */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@Shadow
	@Final
	@Mutable
	private Int2ObjectMap<ParticleProvider<?>> providers;

	/** Forge's field, which has the game's name and another type. */
	@Shadow(remap = false)
	@Final
	private Map<ResourceLocation, ParticleProvider<?>> field_3835;

	/** Before the constructor registers the game's own. */
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;registerProviders()V"))
	private void ffml$oneTable(CallbackInfo ci) {
		providers = new ProvidersByNumber(field_3835);
	}
}
