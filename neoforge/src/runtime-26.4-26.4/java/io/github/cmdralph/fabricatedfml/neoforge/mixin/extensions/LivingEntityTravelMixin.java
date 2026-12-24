package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.SilentFluid;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.fluids.InFluidPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game moves whoever is in a fluid but not in water as in lava, which is where Fabric API has the fluids of Fabric mods
 * move them. NeoForge moves them as in water.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityTravelMixin {
	@Unique
	private static final InFluidPredicate<LivingEntity> ffml$SILENT = (entity, fluid, depth) -> ((SilentFluid.Asked) fluid.value()).ffml$isSilent();

	@ModifyExpressionValue(method = "travelInFluid(Lnet/minecraft/world/phys/Vec3;)V", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInLava()Z"))
	private boolean ffml$orInSilent(boolean isInLava) {
		LivingEntity self = (LivingEntity) (Object) this;
		return isInLava || !self.isInWater() && self.isInFluidMatching(self, ffml$SILENT);
	}
}
