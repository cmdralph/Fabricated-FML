package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.data.tags.TagsProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TagsProvider.class)
public interface TagsProviderAccess {
	@Accessor("modId")
	String ffml$modId();
}
