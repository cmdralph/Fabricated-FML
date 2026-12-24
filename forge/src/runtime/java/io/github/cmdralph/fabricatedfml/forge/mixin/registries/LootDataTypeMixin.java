package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Optional;

import com.google.gson.JsonElement;
import io.github.cmdralph.fabricatedfml.forge.LootReading;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.storage.loot.LootDataType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's constructor sets only Forge's reader, so the game's {@code deserialize}, which stays in use because Fabric API's
 * load conditions hang on its callers, goes through that one.
 */
@Mixin(LootDataType.class)
abstract class LootDataTypeMixin<T> {
	@Shadow(remap = false) // Forge's, which keeps its name.
	public abstract Optional<T> deserialize(ResourceLocation id, JsonElement json, ResourceManager resources);

	@Inject(method = "deserialize(Lnet/minecraft/resources/ResourceLocation;Lcom/google/gson/JsonElement;)Ljava/util/Optional;",
			at = @At("HEAD"), cancellable = true)
	private void ffml$forgeReader(ResourceLocation id, JsonElement json, CallbackInfoReturnable<Optional<T>> callback) {
		callback.setReturnValue(deserialize(id, json, LootReading.resources()));
	}
}
