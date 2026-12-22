package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(RegistryFriendlyByteBuf.class)
abstract class RegistryFriendlyByteBufMixin {
	public ConnectionType connectionType = ConnectionType.OTHER;
}
