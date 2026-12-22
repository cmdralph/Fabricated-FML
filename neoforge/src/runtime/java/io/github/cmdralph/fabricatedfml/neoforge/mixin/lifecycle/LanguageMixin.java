package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.neoforge.ModLanguage;
import net.minecraft.locale.Language;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Language.class)
abstract class LanguageMixin {
	@ModifyReturnValue(method = "loadDefault", at = @At("RETURN"))
	private static Language ffml$withMods(Language vanilla) {
		return ModLanguage.over(vanilla);
	}
}
