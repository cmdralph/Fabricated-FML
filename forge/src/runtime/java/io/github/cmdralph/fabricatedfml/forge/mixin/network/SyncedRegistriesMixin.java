package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryManager;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge's handshake syncs only the registries that are not the game's own: Fabric API numbers those, and syncs them
 * when the player has joined. What a client is told to expect and what it is sent agree.
 */
@Mixin(value = RegistryManager.class, remap = false)
abstract class SyncedRegistriesMixin {
	@ModifyExpressionValue(method = "takeSnapshot", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraftforge/registries/RegistryManager;synced:Ljava/util/Set;"))
	private Set<ResourceLocation> ffml$sentSnapshots(Set<ResourceLocation> synced) {
		Set<ResourceLocation> games = RegistryManager.getVanillaRegistryKeys();
		return synced.stream().filter(name -> !games.contains(name)).collect(Collectors.toSet());
	}

	@ModifyReturnValue(method = "getRegistryNamesForSyncToClient", at = @At("RETURN"))
	private static List<ResourceLocation> ffml$expectedSnapshots(List<ResourceLocation> names) {
		Set<ResourceLocation> games = RegistryManager.getVanillaRegistryKeys();
		return names.stream().filter(name -> !games.contains(name)).collect(Collectors.toList());
	}
}
