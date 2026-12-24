package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import net.fabricmc.fabric.impl.networking.UntrackedNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Fabric API keeps the networking of each player's listener, with the player, its level and the server, until the player
 * leaves, and tells Fabric's mods of it. A fake player of Forge's never leaves. It is marked as Fabric API marks its own.
 */
@Mixin(targets = "net.minecraftforge.common.util.FakePlayer$FakePlayerNetHandler", remap = false)
abstract class FakePlayerNetworkingMixin implements UntrackedNetworkHandler {
}
