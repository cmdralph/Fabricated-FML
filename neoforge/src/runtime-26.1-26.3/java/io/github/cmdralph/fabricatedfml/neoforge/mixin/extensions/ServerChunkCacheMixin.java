package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerChunkCache.class)
abstract class ServerChunkCacheMixin {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/world/level/storage/SavedDataStorage"))
	private SavedDataStorage ffml$ofLevel(SavedDataStorage storage, @Local(argsOnly = true) ServerLevel level) {
		storage.level = level;
		return storage;
	}
}
