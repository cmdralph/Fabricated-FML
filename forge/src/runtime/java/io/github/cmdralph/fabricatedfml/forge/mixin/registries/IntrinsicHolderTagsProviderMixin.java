package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.ModIdHolder;
import net.minecraft.data.tags.IntrinsicHolderTagsProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(IntrinsicHolderTagsProvider.class)
abstract class IntrinsicHolderTagsProviderMixin {
	@ModifyReturnValue(
			method = "tag(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/data/tags/IntrinsicHolderTagsProvider$IntrinsicTagAppender;",
			at = @At("RETURN"))
	private IntrinsicHolderTagsProvider.IntrinsicTagAppender<?> ffml$forMod(IntrinsicHolderTagsProvider.IntrinsicTagAppender<?> appender) {
		((ModIdHolder) appender).ffml$modId(((TagsProviderAccess) this).ffml$modId());
		return appender;
	}
}
