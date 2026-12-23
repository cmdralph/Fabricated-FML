package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.github.cmdralph.fabricatedfml.neoforge.DataConditions;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's load conditions in the game's reading of data files, which Fabric API's conditions need kept. */
@Mixin(SimpleJsonResourceReloadListener.class)
abstract class DataConditionsMixin {
	@WrapOperation(method = "scanDirectory(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/FileToIdConverter;Lcom/mojang/serialization/DynamicOps;Lcom/mojang/serialization/Codec;Ljava/util/Map;)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
	private static DataResult<?> ffml$conditions(Codec<?> codec, DynamicOps<JsonElement> ops, Object file, Operation<DataResult<?>> original) {
		return DataConditions.leftOut(ops, file) ? DataResult.success(DataConditions.SKIPPED) : original.call(codec, ops, DataConditions.content(file));
	}

	@Inject(method = "lambda$scanDirectory$0", at = @At("HEAD"), cancellable = true)
	private static void ffml$skip(Map<?, ?> result, Identifier id, Object parsed, CallbackInfo ci) {
		if (parsed == DataConditions.SKIPPED) {
			ci.cancel();
		}
	}
}
