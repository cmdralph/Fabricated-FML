package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Consumer;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltinRegistryBuilder;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The game stops when a registry lacks its default, and logs an error when one is empty. On NeoForge it looks before the
 * mods add theirs, on Fabric after.
 */
@Mixin(BuiltinRegistryBuilder.class)
abstract class BuiltinRegistryBuilderMixin {
	@ModifyArg(method = "validate", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;forEach(Ljava/util/function/Consumer;)V"))
	private static Consumer<Registry<?>> ffml$onlyTheGames(Consumer<Registry<?>> check) {
		return registry -> {
			if (registry.key().identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) check.accept(registry);
		};
	}
}
