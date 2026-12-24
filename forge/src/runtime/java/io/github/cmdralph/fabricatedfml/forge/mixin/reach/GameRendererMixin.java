package io.github.cmdralph.fabricatedfml.forge.mixin.reach;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What the crosshair points at, with Forge's two reaches: the game's ray goes as far as the longer one, a block past the
 * block reach is a miss, and an entity past the entity reach is one too.
 */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@Shadow
	@Final
	Minecraft minecraft;

	@ModifyExpressionValue(method = "pick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;getPickRange()F"))
	private float ffml$longerReach(float range) {
		return (float) Math.max(range, minecraft.player.getEntityReach());
	}

	/** Creative players' reach is in their reaches already. */
	@ModifyExpressionValue(method = "pick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;hasFarPickRange()Z"))
	private boolean ffml$noFixedCreativeReach(boolean far) {
		return false;
	}

	/** The distance past which the game looks at whether an entity is too far: any distance. */
	@ModifyConstant(method = "pick", constant = @Constant(doubleValue = 3.0))
	private double ffml$alwaysCheckEntities(double threshold) {
		return 0.0;
	}

	@ModifyConstant(method = "pick", constant = @Constant(doubleValue = 9.0))
	private double ffml$entityReachSquared(double squared) {
		double reach = minecraft.player.getEntityReach();
		return reach * reach;
	}

	@Inject(method = "pick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Entity;getViewVector(F)Lnet/minecraft/world/phys/Vec3;"))
	private void ffml$blockOutOfReach(float partialTick, CallbackInfo ci) {
		HitResult hit = minecraft.hitResult;
		if (hit == null || hit.getType() == HitResult.Type.MISS) return;
		Entity camera = minecraft.getCameraEntity();
		Vec3 eyes = camera.getEyePosition(partialTick);
		double reach = minecraft.player.getBlockReach();
		Vec3 at = hit.getLocation();
		if (at.distanceToSqr(eyes) <= reach * reach) return;
		minecraft.hitResult = BlockHitResult.miss(at, Direction.getNearest(eyes.x, eyes.y, eyes.z), BlockPos.containing(at));
	}
}
