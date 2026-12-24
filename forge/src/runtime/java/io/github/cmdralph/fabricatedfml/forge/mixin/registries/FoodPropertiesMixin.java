package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.datafixers.util.Pair;
import io.github.cmdralph.fabricatedfml.forge.SuppliedEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A food's builder and its getter stay the game's, and the list may hold the suppliers of Forge's builder. */
@Mixin(FoodProperties.class)
abstract class FoodPropertiesMixin {
	@ModifyReturnValue(method = "getEffects", at = @At("RETURN"))
	private List<Pair<MobEffectInstance, Float>> ffml$asked(List<Pair<MobEffectInstance, Float>> effects) {
		return SuppliedEffects.of(effects);
	}
}
