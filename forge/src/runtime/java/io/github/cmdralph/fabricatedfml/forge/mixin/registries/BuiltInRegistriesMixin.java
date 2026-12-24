package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraftforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game takes an empty registry for one that failed to load and logs an error. Those of Forge and its mods may well be empty. */
@Mixin(BuiltInRegistries.class)
abstract class BuiltInRegistriesMixin {
	@WrapOperation(method = "validate", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;forEach(Ljava/util/function/Consumer;)V"))
	private static void ffml$mayBeEmpty(Registry<Registry<?>> registries, Consumer<Registry<?>> check, Operation<Void> forEach) {
		Consumer<Registry<?>> others = registry -> {
			if (!registry.keySet().isEmpty() || RegistryManager.ACTIVE.getRegistry(registry.key().location()) == null) check.accept(registry);
		};
		forEach.call(registries, others);
	}
}
