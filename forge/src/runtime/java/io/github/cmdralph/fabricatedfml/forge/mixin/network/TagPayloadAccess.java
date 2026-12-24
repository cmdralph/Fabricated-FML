package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.Map;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagNetworkSerialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TagNetworkSerialization.NetworkPayload.class)
public interface TagPayloadAccess {
	@Accessor("tags")
	Map<ResourceLocation, IntList> ffml$tags();

	@Invoker("<init>")
	static TagNetworkSerialization.NetworkPayload ffml$create(Map<ResourceLocation, IntList> tags) {
		throw new AssertionError("Mixin puts the constructor here");
	}
}
