package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.List;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MappedRegistry.class)
public interface MappedRegistryAccess<T> {
	@Accessor("byId")
	ObjectList<Holder.Reference<T>> ffml$byId();

	@Accessor("toId")
	Object2IntMap<T> ffml$toId();

	@Accessor("holdersInOrder")
	void ffml$holdersInOrder(List<Holder.Reference<T>> holders);
}
