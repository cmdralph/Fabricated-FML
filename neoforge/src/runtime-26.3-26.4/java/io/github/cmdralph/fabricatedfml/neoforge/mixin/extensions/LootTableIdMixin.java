package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Decoder;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceManagerRegistryLoadTask;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.common.loot.LootTableIdCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge gives each loot table its id as it is read; Fabric API then builds the table anew, without it. The high
 * priority puts this around Fabric API's step, and the id on what that made.
 */
@Mixin(value = ResourceManagerRegistryLoadTask.class, priority = 1500)
abstract class LootTableIdMixin {
	@WrapOperation(method = "lambda$load$2", at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/RegistryLoadTask$PendingRegistration;loadFromResource(Lcom/mojang/serialization/Decoder;Lnet/minecraft/resources/RegistryOps;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/server/packs/resources/Resource;)Lcom/mojang/datafixers/util/Either;"))
	private <T> Either<T, Exception> ffml$named(Decoder<T> decoder, RegistryOps<JsonElement> ops, ResourceKey<T> key, Resource resource,
			Operation<Either<T, Exception>> original) {
		Either<T, Exception> read = original.call(decoder, ops, key, resource);
		if (read.left().orElse(null) instanceof LootTable table && table.getLootTableId().equals(LootTableIdCondition.UNKNOWN_LOOT_TABLE)) {
			table.setLootTableId(key.identifier());
		}
		return read;
	}
}
