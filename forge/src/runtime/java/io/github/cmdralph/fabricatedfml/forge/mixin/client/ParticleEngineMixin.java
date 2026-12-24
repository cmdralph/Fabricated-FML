package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import io.github.cmdralph.fabricatedfml.forge.ProvidersByNumber;
import java.util.Map;
import org.spongepowered.asm.mixin.Unique;
import org.objectweb.asm.Opcodes;
import net.minecraft.resources.ResourceLocation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

	/** Forge's table, which has the name of the game's field and another type. */
	@Unique
	private Map<ResourceLocation, ParticleProvider<?>> ffml$byName;

	// Named in Intermediary: Forge's field is in no mapping.
	@WrapOperation(method = "<init>", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, remap = false,
			target = "Lnet/minecraft/class_702;field_3835:Ljava/util/Map;"))
	private void ffml$forgeTable(ParticleEngine engine, Map<ResourceLocation, ParticleProvider<?>> byName, Operation<Void> original) {
		ffml$byName = byName;
		original.call(engine, byName);
	}

	/** Before the constructor registers the game's own. */
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;registerProviders()V"))
	private void ffml$oneTable(CallbackInfo ci) {
		providers = new ProvidersByNumber(ffml$byName);
	}
}
