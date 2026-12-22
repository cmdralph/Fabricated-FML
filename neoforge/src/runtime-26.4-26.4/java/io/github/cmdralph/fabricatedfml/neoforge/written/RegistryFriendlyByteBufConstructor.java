package io.github.cmdralph.fabricatedfml.neoforge.written;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.IdMapProvider;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;

abstract class RegistryFriendlyByteBufConstructor extends RegistryFriendlyByteBuf {
	public RegistryFriendlyByteBufConstructor(ByteBuf source, HolderGetter.Provider registries, IdMapProvider ids, ConnectionType connectionType) {
		super(source, registries, ids);
		this.connectionType = connectionType;
	}
}
