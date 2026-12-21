package io.github.cmdralph.fabricatedfml.neoforge.mixin.friction;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractBoat.class)
abstract class AbstractBoatMixin {
	@ModifyExpressionValue(method = "getGroundFriction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getFriction()F"))
	private float ffml$friction(float friction, @Local BlockState state, @Local BlockPos.MutableBlockPos pos) {
		AbstractBoat boat = (AbstractBoat) (Object) this;
		return state.getFriction(boat.level(), pos, boat);
	}
}
