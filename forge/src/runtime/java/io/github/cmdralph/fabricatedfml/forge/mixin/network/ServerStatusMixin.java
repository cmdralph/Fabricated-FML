package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.Optional;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraftforge.network.ServerStatusPing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game's constructor, which Fabric mods call, leaves what Forge added to the record unset, and writing such a status
 * would fail. Forge's codec and Forge itself ask this method. A mixin into the constructor would not do: Forge's code
 * builds the record with a constructor of its own, and every hook for the server list's mark would be left out.
 */
@Mixin(ServerStatus.class)
abstract class ServerStatusMixin {
	@ModifyReturnValue(method = "forgeData", at = @At("RETURN"), remap = false)
	private Optional<ServerStatusPing> ffml$noForgeData(Optional<ServerStatusPing> data) {
		return data == null ? Optional.empty() : data;
	}
}
