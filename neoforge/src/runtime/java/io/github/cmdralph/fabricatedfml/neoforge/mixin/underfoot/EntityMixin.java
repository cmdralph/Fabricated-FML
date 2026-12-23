package io.github.cmdralph.fabricatedfml.neoforge.mixin.underfoot;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge asks the block under a sprinting entity for its own effects first. The game's method stays, for Fabric API's
 * change to its particle, so a block that has made them looks like one without particles of the game's.
 */
@Mixin(Entity.class)
abstract class EntityMixin {
	@ModifyExpressionValue(method = "spawnSprintParticle", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
	private RenderShape ffml$running(RenderShape shape, @Local(name = "blockState") BlockState state, @Local(name = "pos") BlockPos pos) {
		Entity entity = (Entity) (Object) this;
		return state.addRunningEffects(entity.level(), pos, entity) ? RenderShape.INVISIBLE : shape;
	}
}
