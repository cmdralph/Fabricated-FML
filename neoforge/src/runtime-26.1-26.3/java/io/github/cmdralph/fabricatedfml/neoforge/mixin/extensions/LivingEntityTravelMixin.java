package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.FluidsByTag;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game moves whoever is in a fluid but not in water as in lava, which is where Fabric API has the fluids of Fabric mods
 * move them. NeoForge does so only in lava, and nothing at all in a fluid that it has no way to move in.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityTravelMixin {
	@ModifyExpressionValue(method = "travelInFluid(Lnet/minecraft/world/phys/Vec3;)V", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInLava()Z"))
	private boolean ffml$orInTagged(boolean isInLava) {
		return isInLava || ((FluidsByTag.Kept) ((LivingEntity) (Object) this).getFluidInteraction()).ffml$isInTagged();
	}
}
