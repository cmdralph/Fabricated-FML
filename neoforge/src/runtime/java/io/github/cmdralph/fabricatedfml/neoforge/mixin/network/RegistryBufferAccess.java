package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RegistryFriendlyByteBuf.class)
public interface RegistryBufferAccess {
	@Mutable
	@Accessor("connectionType")
	void ffml$setConnectionType(ConnectionType type);
}
