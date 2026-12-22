package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.serialization.Codec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A level's storage gives its level to the types it makes, reads and writes. */
@Mixin(SavedDataStorage.class)
abstract class LevelSavedDataMixin {
	public ServerLevel level;

	@WrapOperation(method = "computeIfAbsent", at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
	private Object ffml$make(Supplier<?> constructor, Operation<Object> original, @Local(argsOnly = true) SavedDataType<?> type) {
		return level == null ? original.call(constructor) : type.factory().create(level);
	}

	@WrapOperation(method = {"readSavedData", "encodeUnchecked"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/saveddata/SavedDataType;codec()Lcom/mojang/serialization/Codec;"))
	private Codec<?> ffml$codec(SavedDataType<?> type, Operation<Codec<?>> original) {
		return level == null ? original.call(type) : (Codec<?>) type.codecFactory().create(level);
	}
}
