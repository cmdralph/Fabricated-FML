package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.forge.OwnAttributes;
import net.minecraft.server.Bootstrap;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.GameData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What Forge does as the game's own contents are complete. The method stays the game's, as Fabric API hooks into it: the
 * registries are remembered as they are without mods, and Forge's channels exist before a mod that reaches into them does.
 */
@Mixin(Bootstrap.class)
abstract class BootstrapMixin {
	@Inject(method = "bootStrap", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;wrapStreams()V"))
	private static void ffml$forges(CallbackInfo info) {
		GameData.vanillaSnapshot();
		NetworkHooks.init();
	}

	/** After Fabric API has noted what of the registries is the game's own. */
	@Inject(method = "bootStrap", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;wrapStreams()V", shift = At.Shift.AFTER))
	private static void ffml$forgesAttributes(CallbackInfo info) {
		OwnAttributes.register();
	}
}
