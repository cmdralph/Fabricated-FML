package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Saved data of mods has no data fix type, and is read as it is. */
@Mixin(SavedDataStorage.class)
abstract class SavedDataStorageMixin {
	@WrapOperation(method = "readTagFromDisk", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/util/datafix/DataFixTypes;update(Lcom/mojang/datafixers/DataFixer;Lnet/minecraft/nbt/CompoundTag;II)Lnet/minecraft/nbt/CompoundTag;"))
	private CompoundTag ffml$update(DataFixTypes type, DataFixer fixer, CompoundTag tag, int from, int to, Operation<CompoundTag> original) {
		return type == null ? tag : original.call(type, fixer, tag, from, to);
	}
}
