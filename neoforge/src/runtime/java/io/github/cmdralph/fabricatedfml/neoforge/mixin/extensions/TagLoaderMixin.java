package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Registry;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;

@Mixin(TagLoader.class)
abstract class TagLoaderMixin {
	@ModifyReturnValue(method = "loadTagsForExistingRegistries", at = @At("RETURN"))
	private static List<Registry.PendingTags<?>> ffml$tags(List<Registry.PendingTags<?>> tags, @Local(argsOnly = true) ResourceManager resources) {
		DataPacks.tags(resources, tags);
		return tags;
	}
}
