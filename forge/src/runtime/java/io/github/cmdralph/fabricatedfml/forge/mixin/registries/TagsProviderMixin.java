package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.ModIdHolder;
import net.minecraft.data.tags.TagsProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TagsProvider.class)
abstract class TagsProviderMixin {
	@ModifyReturnValue(method = "tag(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/data/tags/TagsProvider$TagAppender;", at = @At("RETURN"))
	private TagsProvider.TagAppender<?> ffml$forMod(TagsProvider.TagAppender<?> appender) {
		((ModIdHolder) appender).ffml$modId(((TagsProviderAccess) this).ffml$modId());
		return appender;
	}
}
