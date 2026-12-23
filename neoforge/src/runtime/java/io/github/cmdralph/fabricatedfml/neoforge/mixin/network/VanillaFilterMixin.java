package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.github.cmdralph.fabricatedfml.neoforge.network.Negotiation;
import net.minecraft.network.Connection;
import net.neoforged.neoforge.network.filters.VanillaConnectionNetworkFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The filter takes out of packets what a client without mods can't read. A client of Fabric has to keep what its own
 * mods add.
 */
@Mixin(value = VanillaConnectionNetworkFilter.class, remap = false)
abstract class VanillaFilterMixin {
	@Inject(method = "isNecessary", at = @At("HEAD"), cancellable = true)
	private void ffml$notForFabric(Connection connection, CallbackInfoReturnable<Boolean> info) {
		if (Negotiation.isFabricClient(connection)) info.setReturnValue(false);
	}
}
