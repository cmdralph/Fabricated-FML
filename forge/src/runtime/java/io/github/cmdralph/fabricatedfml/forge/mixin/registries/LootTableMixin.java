package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSet;
import org.apache.commons.lang3.ArrayUtils;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's table keeps its pools in a list, and its own constructor sets nothing else. Fabric API's loot events read the
 * game's array, which therefore is kept the same.
 */
@Mixin(value = LootTable.class, priority = 500)
abstract class LootTableMixin {
	@Shadow
	@Final
	@Mutable
	private LootPool[] pools;

	@Inject(method = "<init>(Lnet/minecraft/world/level/storage/loot/parameters/LootContextParamSet;Lnet/minecraft/resources/ResourceLocation;[Lnet/minecraft/world/level/storage/loot/LootPool;[Lnet/minecraft/world/level/storage/loot/functions/LootItemFunction;)V",
			at = @At("TAIL"))
	private void ffml$pools(LootContextParamSet paramSet, ResourceLocation sequence, LootPool[] given, LootItemFunction[] functions,
			CallbackInfo callback) {
		pools = given;
	}

	@Inject(method = "addPool", at = @At("TAIL"))
	private void ffml$added(LootPool pool, CallbackInfo callback) {
		pools = ArrayUtils.add(pools, pool);
	}

	@Inject(method = "removePool", at = @At("RETURN"))
	private void ffml$removed(String name, CallbackInfoReturnable<LootPool> callback) {
		if (callback.getReturnValue() != null) pools = ArrayUtils.removeElement(pools, callback.getReturnValue());
	}
}
