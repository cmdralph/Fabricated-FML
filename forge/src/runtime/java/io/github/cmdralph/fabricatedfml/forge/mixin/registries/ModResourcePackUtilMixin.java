package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;

import io.github.cmdralph.fabricatedfml.forge.ModPacks;
import net.fabricmc.fabric.api.resource.ModResourcePack;
import net.fabricmc.fabric.impl.resource.loader.ModResourcePackUtil;
import net.minecraft.server.packs.PackType;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ModResourcePackUtil.class, remap = false)
abstract class ModResourcePackUtilMixin {
	@Inject(method = "appendModResourcePacks", at = @At("RETURN"))
	private static void ffml$inModOrder(List<ModResourcePack> packs, PackType type, @Nullable String subPath, CallbackInfo callback) {
		ModPacks.order(packs);
	}
}
