package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager;
import net.fabricmc.fabric.impl.registry.sync.packet.RegistrySyncPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric API turns away at once a client that can't sync registries, unless there is nothing it needs to know. Such a
 * client doesn't have Fabric API, so NeoForge's own entries are no reason. It asks before NeoForge's handshake can be
 * done; {@link RegistrySyncTaskMixin} sees to the clients that can sync.
 */
@Mixin(value = RegistrySyncManager.class, remap = false)
abstract class RegistrySyncMixin {
	@ModifyExpressionValue(method = "configureClient", at = @At(value = "INVOKE",
			target = "Lnet/fabricmc/fabric/impl/registry/sync/RegistrySyncManager;createAndPopulateRegistryMap()Ljava/util/Map;"))
	private static Map<Identifier, Object2IntMap<Identifier>> ffml$withoutFabricApi(Map<Identifier, Object2IntMap<Identifier>> map,
			@Local(argsOnly = true) ServerConfigurationPacketListenerImpl listener) {
		if (map == null || ServerConfigurationNetworking.canSend(listener, RegistrySyncPayload.ID)) return map;
		Map<Identifier, Object2IntMap<Identifier>> others = OtherClients.registries(map);
		return others.isEmpty() ? null : others;
	}
}
