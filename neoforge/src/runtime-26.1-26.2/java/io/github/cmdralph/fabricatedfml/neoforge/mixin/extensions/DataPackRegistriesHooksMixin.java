package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.neoforged.neoforge.registries.AddedDataPacks;
import net.neoforged.neoforge.registries.DataPackRegistriesHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DataPackRegistriesHooks.class)
abstract class DataPackRegistriesHooksMixin {
	@Inject(method = "addRegistryCodec", at = @At("TAIL"))
	private static void ffml$add(@Coerce Record data, CallbackInfo info) {
		AddedDataPacks.add(data);
	}
}
