package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.FluidTypes;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's {@code getFluidType} throws for a fluid that is neither the game's nor says what it is. Such a fluid keeps no
 * type, so that it is told by its tags whenever it is asked for.
 */
@Mixin(Fluid.class)
abstract class FluidMixin {
	@WrapOperation(method = "getFluidType", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;getVanillaFluidType(Lnet/minecraft/world/level/material/Fluid;)Lnet/neoforged/neoforge/fluids/FluidType;"))
	private @Nullable FluidType ffml$knownOnly(Fluid fluid, Operation<FluidType> original) {
		return FluidTypes.isKnown(fluid) ? original.call(fluid) : null;
	}

	@ModifyReturnValue(method = "getFluidType", at = @At("RETURN"))
	private FluidType ffml$byTags(@Nullable FluidType type) {
		return type != null ? type : FluidTypes.ofTags((Fluid) (Object) this);
	}
}
