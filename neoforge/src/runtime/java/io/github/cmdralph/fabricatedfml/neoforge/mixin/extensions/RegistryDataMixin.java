package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Consumer;

import net.minecraft.resources.RegistryDataLoader;
import net.neoforged.neoforge.registries.RegistryBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RegistryDataLoader.RegistryData.class)
abstract class RegistryDataMixin<T> {
	public Consumer<RegistryBuilder<T>> registryBuilderConsumer;

	@Inject(method = "<init>(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;Lnet/minecraft/resources/RegistryValidator;)V", at = @At("TAIL"))
	private void ffml$plain(CallbackInfo info) {
		registryBuilderConsumer = builder -> {
		};
	}

	public Consumer<RegistryBuilder<T>> registryBuilderConsumer() {
		return registryBuilderConsumer;
	}
}
