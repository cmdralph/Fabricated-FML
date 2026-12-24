package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.List;

import io.github.cmdralph.fabricatedfml.forge.network.FabricInstall;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Our channel is made with Forge's own, before the mods' channels and long before channels are locked. */
@Mixin(targets = "net.minecraftforge.network.NetworkInitialization", remap = false)
abstract class FabricInstallChannelMixin {
	@Inject(method = "buildMCRegistrationChannels", at = @At("HEAD"))
	private static void ffml$ourChannel(CallbackInfoReturnable<List<EventNetworkChannel>> info) {
		FabricInstall.register();
	}
}
