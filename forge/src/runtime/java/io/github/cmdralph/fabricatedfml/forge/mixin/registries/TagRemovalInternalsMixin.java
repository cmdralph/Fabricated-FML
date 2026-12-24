package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.TagRemovals;
import net.fabricmc.fabric.impl.tag.TagRemovalInternals;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric API guesses a tag's name from the path of its file, and takes a folder in the name, as in {@code forge:ores/iron}, for
 * part of the registry's. Forge's common tags are mostly such, and the loader has the name.
 */
@Mixin(value = TagRemovalInternals.class, remap = false)
abstract class TagRemovalInternalsMixin {
	@ModifyReturnValue(method = "normalizeTagResourceId", at = @At("RETURN"))
	private static ResourceLocation ffml$loadersName(ResourceLocation guessed) {
		return TagRemovals.tagRead(guessed);
	}
}
