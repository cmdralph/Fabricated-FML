package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MappedRegistry.class)
public interface MappedRegistryAccess<T> {
	@Accessor("byId")
	ObjectList<Holder.Reference<T>> ffml$byId();

	@Accessor("toId")
	Reference2IntMap<T> ffml$toId();
}
