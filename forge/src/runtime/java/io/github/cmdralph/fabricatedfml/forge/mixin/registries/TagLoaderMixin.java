package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;
import java.util.Map;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.TagRemovals;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Which tag the file that is read belongs to, for the list of what Fabric API takes out of it. */
@Mixin(TagLoader.class)
abstract class TagLoaderMixin {
	@WrapOperation(method = "load", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/resources/FileToIdConverter;fileToId(Lnet/minecraft/resources/ResourceLocation;)"
					+ "Lnet/minecraft/resources/ResourceLocation;"))
	private ResourceLocation ffml$tagOfFile(FileToIdConverter files, ResourceLocation file, Operation<ResourceLocation> original) {
		ResourceLocation tag = original.call(files, file);
		TagRemovals.reading(tag);
		return tag;
	}

	@Inject(method = "load", at = @At("RETURN"))
	private void ffml$read(ResourceManager resources, CallbackInfoReturnable<Map<ResourceLocation, List<TagLoader.EntryWithSource>>> info) {
		TagRemovals.read();
	}
}
