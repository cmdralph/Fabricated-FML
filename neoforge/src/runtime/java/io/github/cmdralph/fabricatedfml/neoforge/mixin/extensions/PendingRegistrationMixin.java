package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import net.neoforged.neoforge.common.util.NeoForgeExtraCodecs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.SkippedEntry;

/** Entries that are loaded only when their conditions are met. */
@Mixin(targets = "net.minecraft.resources.RegistryLoadTask$PendingRegistration")
abstract class PendingRegistrationMixin {
	@WrapOperation(method = "loadFromResource", at = @At(value = "INVOKE",
			target = "Lcom/mojang/serialization/Decoder;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
	private static DataResult<?> ffml$conditions(Decoder<?> decoder, DynamicOps<JsonElement> ops, Object json, Operation<DataResult<?>> original) {
		if (!(json instanceof JsonElement element) || !element.isJsonObject() || !element.getAsJsonObject().has(ConditionalOps.DEFAULT_CONDITIONS_KEY)) {
			return original.call(decoder, ops, json);
		}
		return ConditionalOps.createConditionalCodec(NeoForgeExtraCodecs.decodeOnly(decoder)).parse(ops, element).map(entry -> {
			if (entry.isEmpty()) throw SkippedEntry.INSTANCE;
			return entry.get();
		});
	}

	@ModifyReturnValue(method = "loadFromResource", at = @At("RETURN"))
	private static Either<?, Exception> ffml$skipped(Either<?, Exception> entry) {
		return entry.right().filter(error -> error.getCause() == SkippedEntry.INSTANCE).isPresent() ? Either.right(SkippedEntry.INSTANCE) : entry;
	}
}
