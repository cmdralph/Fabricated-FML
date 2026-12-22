package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;

import net.minecraft.resources.RegistryDataLoader;
import net.neoforged.neoforge.registries.DataPackRegistriesHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge starts its record from the game's lists. The lists stay the game's own, as Fabric API extends them its way. */
@Mixin(RegistryDataLoader.class)
abstract class RegistryListsMixin {
	@Shadow
	@Final
	public static List<RegistryDataLoader.RegistryData<?>> WORLD_REGISTRIES;
	@Shadow
	@Final
	public static List<RegistryDataLoader.RegistryData<?>> RELOADABLE_REGISTRIES;
	@Shadow
	@Final
	public static List<RegistryDataLoader.RegistryData<?>> SYNCHRONIZED_REGISTRIES;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$record(CallbackInfo info) {
		DataPackRegistriesHooks.captureWorldRegistries(WORLD_REGISTRIES);
		DataPackRegistriesHooks.captureReloadableRegistries(RELOADABLE_REGISTRIES);
		DataPackRegistriesHooks.captureSyncedRegistries(SYNCHRONIZED_REGISTRIES);
	}
}
