package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Consumer;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The game reports empty registries as errors. On NeoForge it looks before the mods add theirs, on Fabric after, and one
 * that nothing uses is no error.
 */
@Mixin(BuiltInRegistries.class)
abstract class BuiltInRegistriesMixin {
	@ModifyArg(method = "validate", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;forEach(Ljava/util/function/Consumer;)V"))
	private static Consumer<Registry<?>> ffml$allowEmpty(Consumer<Registry<?>> check) {
		return registry -> {
			boolean games = registry.key().identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE);
			if (games || !registry.keySet().isEmpty()) check.accept(registry);
		};
	}
}
