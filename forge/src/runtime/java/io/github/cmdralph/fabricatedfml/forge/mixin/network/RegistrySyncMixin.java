package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.forge.network.OtherClients;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric API's client turns itself away if it is sent entries it doesn't have. A client without Forge doesn't have
 * Forge's own, and one with Forge need not have a Fabric mod's potion: neither is a reason to keep it out.
 */
@Mixin(value = RegistrySyncManager.class, remap = false)
abstract class RegistrySyncMixin {
	@ModifyExpressionValue(method = "sendPacket*", at = @At(value = "INVOKE",
			target = "Lnet/fabricmc/fabric/impl/registry/sync/RegistrySyncManager;createAndPopulateRegistryMap(ZLjava/util/Map;)Ljava/util/Map;"))
	private static Map<ResourceLocation, Object2IntMap<ResourceLocation>> ffml$forTheClient(
			Map<ResourceLocation, Object2IntMap<ResourceLocation>> map, @Local(argsOnly = true) ServerPlayer player) {
		if (map == null) return null;
		if (!NetworkHooks.isVanillaConnection(player.connection.connection)) return OtherClients.forForges(map);
		Map<ResourceLocation, Object2IntMap<ResourceLocation>> others = OtherClients.registries(map);
		return others.isEmpty() ? null : others;
	}
}
