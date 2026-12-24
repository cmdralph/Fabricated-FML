package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.forge.GameRegistryView;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.tags.TagKey;
import net.minecraftforge.registries.VanillaForgeRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What Forge adds to the game's {@code registerMapping} and {@code bindTags}, which stay the game's for Fabric API. */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryMixin<T> implements GameRegistryView<T> {
	@Shadow
	private volatile Map<TagKey<T>, HolderSet.Named<T>> tags;

	@Unique
	private VanillaForgeRegistry<T> ffml$view;

	@Shadow
	public abstract void markKnown();

	@Override
	public void ffml$view(VanillaForgeRegistry<T> view) {
		ffml$view = view;
	}

	/** Forge registers mods' entries in the order in which the registries were first filled: blocks before items. */
	@Inject(method = "registerMapping", at = @At("HEAD"))
	private void ffml$markKnown(CallbackInfoReturnable<Holder.Reference<T>> callback) {
		markKnown();
	}

	@ModifyVariable(method = "bindTags", at = @At("HEAD"), argsOnly = true)
	private Map<TagKey<T>, List<Holder<T>>> ffml$optionalTags(Map<TagKey<T>, List<Holder<T>>> loaded) {
		return ffml$view == null ? loaded : ffml$view.withOptionalTags(loaded);
	}

	@Inject(method = "bindTags", at = @At("TAIL"))
	private void ffml$forgeTags(CallbackInfo callback) {
		if (ffml$view != null) ffml$view.tagsBound(tags);
	}
}
