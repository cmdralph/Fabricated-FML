package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import io.github.cmdralph.fabricatedfml.neoforge.LootTables;
import java.util.List;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.storage.loot.Validatable;
import net.neoforged.neoforge.common.conditions.ConditionContext;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's loading of loot files in the game's methods, which stay for Fabric API's events: ops that carry the context
 * of load conditions, each table's id and {@code LootTableLoadEvent}. The low priority puts the ops inside Fabric API's
 * note of them, which so finds them again for its events.
 */
@Mixin(value = ReloadableServerRegistries.class, priority = 500)
abstract class ReloadableServerRegistriesMixin {
	@WrapOperation(method = "reload", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/HolderLookup$Provider;createSerializationContext(Lcom/mojang/serialization/DynamicOps;)Lnet/minecraft/resources/RegistryOps;"))
	private static RegistryOps<JsonElement> ffml$conditions(HolderLookup.Provider provider, DynamicOps<JsonElement> ops,
			Operation<RegistryOps<JsonElement>> original, @Local(argsOnly = true) List<Registry.PendingTags<?>> tags) {
		return new ConditionalOps<>(original.call(provider, ops),
				new ConditionContext(tags, RegistryAccess.EMPTY, provider, FeatureFlags.VANILLA_SET));
	}

	@WrapOperation(method = "lambda$scheduleRegistryLoad$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleJsonResourceReloadListener;scanDirectory(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/DynamicOps;Lcom/mojang/serialization/Codec;Ljava/util/Map;)V"))
	private static <T extends Validatable> void ffml$loaded(ResourceManager manager, ResourceKey<? extends Registry<T>> registry,
			DynamicOps<JsonElement> ops, Codec<T> codec, Map<Identifier, T> elements, Operation<Void> original) {
		original.call(manager, registry, ops, codec, elements);
		LootTables.loaded((RegistryOps<JsonElement>) ops, elements);
	}

	@ModifyReturnValue(method = "lambda$scheduleRegistryLoad$0", at = @At("RETURN"))
	private static WritableRegistry<?> ffml$named(WritableRegistry<?> registry) {
		LootTables.name(registry);
		return registry;
	}
}
