package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.UnaryOperator;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.stats.RecipeBookSettings;
import net.minecraft.world.inventory.RecipeBookType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game's switch over recipe books has no case for one that a mod adds. Its state is kept while the game runs; NeoForge
 * also saves it and sends it to the client, which isn't done here.
 */
@Mixin(RecipeBookSettings.class)
abstract class RecipeBookSettingsMixin {
	@Unique
	private final Map<RecipeBookType, RecipeBookSettings.TypeSettings> ffml$added = new EnumMap<>(RecipeBookType.class);

	@Unique
	private static boolean ffml$isAdded(RecipeBookType type) {
		return type != RecipeBookType.CRAFTING && type != RecipeBookType.FURNACE && type != RecipeBookType.BLAST_FURNACE && type != RecipeBookType.SMOKER;
	}

	@Inject(method = "getSettings", at = @At("HEAD"), cancellable = true)
	private void ffml$get(RecipeBookType type, CallbackInfoReturnable<RecipeBookSettings.TypeSettings> result) {
		if (ffml$isAdded(type)) result.setReturnValue(ffml$added.getOrDefault(type, RecipeBookSettings.TypeSettings.DEFAULT));
	}

	@Inject(method = "updateSettings", at = @At("HEAD"), cancellable = true)
	private void ffml$update(RecipeBookType type, UnaryOperator<RecipeBookSettings.TypeSettings> change, CallbackInfo info) {
		if (!ffml$isAdded(type)) return;
		ffml$added.put(type, change.apply(ffml$added.getOrDefault(type, RecipeBookSettings.TypeSettings.DEFAULT)));
		info.cancel();
	}

	@ModifyReturnValue(method = "copy", at = @At("RETURN"))
	private RecipeBookSettings ffml$copy(RecipeBookSettings copy) {
		((RecipeBookSettingsMixin) (Object) copy).ffml$added.putAll(ffml$added);
		return copy;
	}

	@Inject(method = "replaceFrom", at = @At("TAIL"))
	private void ffml$replace(RecipeBookSettings other, CallbackInfo info) {
		ffml$added.clear();
		ffml$added.putAll(((RecipeBookSettingsMixin) (Object) other).ffml$added);
	}
}
