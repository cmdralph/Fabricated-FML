package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import io.github.cmdralph.fabricatedfml.neoforge.SkippedEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge gives each loot table its id as it is read and lets {@code LootTableLoadEvent} change or drop it, in the
 * game's method that stays. The high priority puts this around the check of load conditions, so that a table whose
 * conditions aren't met is never seen.
 */
@Mixin(targets = "net.minecraft.resources.RegistryLoadTask$PendingRegistration", priority = 1500)
abstract class LootTableLoadMixin {
	@WrapOperation(method = "loadFromResource", at = @At(value = "INVOKE",
			target = "Lcom/mojang/serialization/Decoder;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
	private static DataResult<?> ffml$lootTable(Decoder<?> decoder, DynamicOps<JsonElement> ops, Object json,
			Operation<DataResult<?>> original, @Local(argsOnly = true) ResourceKey<?> key) {
		return original.call(decoder, ops, json)
				.map(value -> value instanceof LootTable table ? ffml$loaded((RegistryOps<JsonElement>) ops, key.identifier(), table) : value);
	}

	private static Object ffml$loaded(RegistryOps<?> ops, Identifier id, LootTable table) {
		table.setLootTableId(id);
		LootTable loaded = EventHooks.loadLootTable(ops::getter, id, table);
		if (loaded == null) throw SkippedEntry.INSTANCE;
		loaded.setLootTableId(id); // one that the event made has none yet
		return loaded;
	}
}
