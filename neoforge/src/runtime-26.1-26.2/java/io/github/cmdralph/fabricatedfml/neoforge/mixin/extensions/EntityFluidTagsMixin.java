package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.FluidsByTag;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** NeoForge has an entity look for the type of a tag. For the tag of a Fabric mod's fluid, which has none, it asks as in the game. */
@Mixin(Entity.class)
abstract class EntityFluidTagsMixin {
	@Shadow
	@Final
	private EntityFluidInteraction fluidInteraction;

	@ModifyExpressionValue(method = "isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isEyeInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)Z"))
	private boolean ffml$isAroundEyes(boolean isAround, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return isAround || !FluidsByTag.hasType(tag) && fluidInteraction.isEyeInFluid(tag);
	}

	@ModifyExpressionValue(method = "getFluidHeight(Lnet/minecraft/tags/TagKey;)D", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getFluidHeight(Lnet/neoforged/neoforge/fluids/FluidType;)D"))
	private double ffml$depth(double depth, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return FluidsByTag.hasType(tag) ? depth : fluidInteraction.getFluidHeight(tag);
	}
}
