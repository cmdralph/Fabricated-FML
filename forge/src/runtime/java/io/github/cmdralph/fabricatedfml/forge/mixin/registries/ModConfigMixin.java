package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import io.github.cmdralph.fabricatedfml.forge.Fuels;
import net.minecraftforge.fml.config.IConfigEvent;
import net.minecraftforge.fml.config.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** How long a Forge mod's item burns may be in its config, which is read after the tags and again when its file changes. */
@Mixin(value = ModConfig.class, remap = false)
abstract class ModConfigMixin {
	/** After the mod has heard of it, as many copy their settings then. */
	@Inject(method = "fireEvent", at = @At("TAIL"))
	private void ffml$forgetFuels(IConfigEvent event, CallbackInfo info) {
		Fuels.forget();
	}
}
