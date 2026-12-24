package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraftforge.registries.DataPackRegistriesHooks;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The registries that Forge's mods fill from data packs go to Fabric API too, which keeps the list the game loads and syncs:
 * the methods of the game that would read Forge's list stay the game's.
 */
@Mixin(value = DataPackRegistriesHooks.class, remap = false)
abstract class DataPackRegistriesHooksMixin {
	@Inject(method = "addRegistryCodec", at = @At("TAIL"))
	private static void ffml$toFabric(@Coerce Object added, CallbackInfo callback) {
		DataPackRegistryDataAccess data = (DataPackRegistryDataAccess) added;
		ffml$add(data.ffml$loaderData(), data.ffml$networkCodec());
	}

	/** @param network null when clients aren't told of the entries */
	@Unique
	@SuppressWarnings("unchecked")
	private static <T> void ffml$add(RegistryDataLoader.RegistryData<T> data, @Nullable Codec<?> network) {
		if (network == null) DynamicRegistries.register(data.key(), data.elementCodec());
		else DynamicRegistries.registerSynced(data.key(), data.elementCodec(), (Codec<T>) network);
	}
}
