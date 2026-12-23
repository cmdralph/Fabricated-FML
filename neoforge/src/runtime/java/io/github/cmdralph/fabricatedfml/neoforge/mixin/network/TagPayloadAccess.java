package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Map;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagNetworkSerialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TagNetworkSerialization.NetworkPayload.class)
public interface TagPayloadAccess {
	@Accessor("tags")
	Map<Identifier, IntList> ffml$tags();

	@Invoker("<init>")
	static TagNetworkSerialization.NetworkPayload ffml$create(Map<Identifier, IntList> tags) {
		throw new AssertionError("Mixin puts the constructor here");
	}
}
