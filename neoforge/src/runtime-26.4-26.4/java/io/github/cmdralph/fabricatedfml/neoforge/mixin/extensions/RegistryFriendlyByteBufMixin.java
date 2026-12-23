package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill it. A first value here would be set again after theirs. */
@Mixin(RegistryFriendlyByteBuf.class)
abstract class RegistryFriendlyByteBufMixin {
	public ConnectionType connectionType;
}
