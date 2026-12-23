package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What Fabric API's registry sync sends to a client. It runs after NeoForge's handshake, so it is known by now whether
 * the client knows NeoForge.
 */
@Mixin(value = RegistrySyncManager.SyncConfigurationTask.class, remap = false)
abstract class RegistrySyncTaskMixin {
	@Shadow
	@Final
	private ServerConfigurationPacketListenerImpl handler;

	@ModifyExpressionValue(method = "start", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/fabricmc/fabric/impl/registry/sync/RegistrySyncManager$SyncConfigurationTask;map:Ljava/util/Map;"))
	private Map<Identifier, Object2IntMap<Identifier>> ffml$forOthers(Map<Identifier, Object2IntMap<Identifier>> map) {
		return handler.getConnectionType().isOther() ? OtherClients.registries(map) : map;
	}
}
