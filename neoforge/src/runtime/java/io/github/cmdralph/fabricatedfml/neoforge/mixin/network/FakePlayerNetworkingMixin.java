package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import net.fabricmc.fabric.impl.networking.UntrackedPacketListener;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Fabric API keeps the networking of each player's listener, with the player, its level and the server, until the player
 * leaves, and tells Fabric's mods of it. A fake player of NeoForge's never leaves. It is marked as Fabric API marks its own.
 */
@Mixin(targets = "net.neoforged.neoforge.common.util.FakePlayer$FakePlayerNetHandler", remap = false)
abstract class FakePlayerNetworkingMixin implements UntrackedPacketListener {
}
