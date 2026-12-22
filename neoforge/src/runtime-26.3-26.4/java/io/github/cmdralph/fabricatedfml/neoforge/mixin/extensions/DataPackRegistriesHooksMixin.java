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
	@Inject(method = "addWorldRegistry", at = @At("TAIL"))
	private static void ffml$world(@Coerce Record data, CallbackInfo info) {
		AddedDataPacks.world(data);
	}

	@Inject(method = "addReloadableRegistry", at = @At("TAIL"))
	private static void ffml$reloadable(@Coerce Record data, CallbackInfo info) {
		AddedDataPacks.reloadable(data);
	}
}
