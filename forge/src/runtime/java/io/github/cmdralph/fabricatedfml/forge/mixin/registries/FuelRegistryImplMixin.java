package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.Fuels;
import net.fabricmc.fabric.impl.content.registry.FuelRegistryImpl;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Forge mod's item says itself how long it burns. Fabric mods ask Fabric API, which has it from the game's list. */
@Mixin(value = FuelRegistryImpl.class, remap = false)
abstract class FuelRegistryImplMixin {
	@ModifyReturnValue(method = "get(Lnet/minecraft/class_1935;)Ljava/lang/Integer;", at = @At("RETURN"))
	private @Nullable Integer ffml$ofTheItem(@Nullable Integer known, ItemLike asked) {
		return Fuels.burnTime(asked.asItem(), known);
	}

	@Inject(method = "resetCache", at = @At("TAIL"))
	private void ffml$forget(CallbackInfo info) {
		Fuels.forget();
	}
}
