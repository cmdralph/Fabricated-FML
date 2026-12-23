package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NeoForge's properties of the game's own fluids, such as that a boat floats on water, which its hooks ask for. */
@Mixin(Fluids.class)
abstract class FluidsMixin {
	private static final String MADE = "Lnet/minecraft/world/level/material/Fluid$Properties;of()Lnet/minecraft/world/level/material/Fluid$Properties;";

	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", target = MADE, ordinal = 0))
	private static Fluid.Properties ffml$empty(Fluid.Properties properties) {
		return properties.applyExtendedEmptyProperties();
	}

	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", target = MADE, ordinal = 1))
	private static Fluid.Properties ffml$water(Fluid.Properties properties) {
		return properties.applyExtendedWaterProperties();
	}

	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", target = MADE, ordinal = 2))
	private static Fluid.Properties ffml$lava(Fluid.Properties properties) {
		return properties.applyExtendedLavaProperties();
	}
}
