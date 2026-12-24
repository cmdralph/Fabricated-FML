package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.fabricmc.fabric.impl.networking.server.ServerLoginNetworkAddon;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Fabric API notes every query a server sends at login, and lets nobody in before each is answered. The answers to
 * Forge's go to Forge alone, which waits for them itself, so noting those would keep every player out.
 */
@Mixin(value = ServerLoginNetworkAddon.class, remap = false)
abstract class ServerLoginAddonMixin {
	/** The channel of {@code LoginWrapper}, which every message of Forge's at login goes through. */
	@Unique
	private static final ResourceLocation FFML$FORGES = new ResourceLocation("fml", "loginwrapper");

	@WrapMethod(method = "registerOutgoingPacket")
	private void ffml$notForges(ClientboundCustomQueryPacket query, Operation<Void> note) {
		if (!FFML$FORGES.equals(query.getIdentifier())) note.call(query);
	}
}
