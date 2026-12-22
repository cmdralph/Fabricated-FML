package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;

import net.minecraft.resources.RegistryDataLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;

@Mixin(RegistryDataLoader.class)
abstract class RegistryDataLoaderMixin {
	@ModifyVariable(method = "load(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/List;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
			at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private static List<RegistryDataLoader.RegistryData<?>> ffml$described(List<RegistryDataLoader.RegistryData<?>> registries) {
		return DataPacks.described(registries);
	}
}
