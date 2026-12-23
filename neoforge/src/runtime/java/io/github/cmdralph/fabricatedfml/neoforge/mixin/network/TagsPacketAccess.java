package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Map;

import net.minecraft.core.Registry;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagNetworkSerialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundUpdateTagsPacket.class)
public interface TagsPacketAccess {
	@Accessor("tags")
	Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload> ffml$tags();
}
