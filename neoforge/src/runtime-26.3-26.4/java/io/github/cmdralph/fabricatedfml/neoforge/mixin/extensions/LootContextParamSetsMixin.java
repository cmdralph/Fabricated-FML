package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.neoforge.internal.AllParamsKeySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** Mods may add loot parameters, which the set of all of them then holds. */
@Mixin(LootContextParamSets.class)
abstract class LootContextParamSetsMixin {
	@WrapOperation(method = "<clinit>", slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=generic")), at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/world/level/storage/loot/parameters/LootContextParamSets;register(Ljava/lang/String;Ljava/util/function/Consumer;)Lnet/minecraft/util/context/ContextKeySet;"))
	private static ContextKeySet ffml$allParams(String name, Consumer<ContextKeySet.Builder> builder, Operation<ContextKeySet> original) {
		return AllParamsKeySet.wrapAndRegister(name, builder);
	}
}
