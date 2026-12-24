package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltinRegistryBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mods fill the registries in the order the game lists its own: blocks need the fluids and sounds to be there.
 *
 * The game stops when a registry lacks its default, and logs an error when one is empty. On NeoForge it looks before the
 * mods add theirs, on Fabric after.
 */
@Mixin(value = BuiltinRegistryBuilder.class, priority = 500)
abstract class BuiltinRegistryBuilderMixin {
	private final List<Identifier> registryOrder = new ArrayList<>();

	@Inject(method = "internalRegister", at = @At("RETURN"))
	private void ffml$order(ResourceKey<?> name, WritableRegistry<?> registry, @Coerce Object bootstrap, CallbackInfoReturnable<?> info) {
		registryOrder.add(name.identifier());
	}

	@ModifyArg(method = "validate", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;forEach(Ljava/util/function/Consumer;)V"))
	private static Consumer<Registry<?>> ffml$onlyTheGames(Consumer<Registry<?>> check) {
		return registry -> {
			if (registry.key().identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) check.accept(registry);
		};
	}

	public List<Identifier> getRegistryOrder() {
		return Collections.unmodifiableList(registryOrder);
	}
}
