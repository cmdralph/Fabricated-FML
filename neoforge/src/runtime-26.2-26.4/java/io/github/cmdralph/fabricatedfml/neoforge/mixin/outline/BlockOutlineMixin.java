package io.github.cmdralph.fabricatedfml.neoforge.mixin.outline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's event on the outline of the block looked at: a mod can hide it or draw its own. The method stays the
 * game's, so that Fabric API's events around it still run.
 */
@Mixin(LevelExtractor.class)
abstract class BlockOutlineMixin {
	@Shadow
	private ClientLevel level;

	@Inject(method = "extractBlockOutline", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
	private void fabricatedFml$post(Camera camera, LevelRenderState render, CallbackInfo info, @Local BlockHitResult hit, @Local BlockPos pos,
			@Local BlockState state, @Local(ordinal = 0) boolean translucent, @Local(ordinal = 1) boolean highContrast,
			@Local CollisionContext context, @Share("fabricatedFml$outline") LocalRef<ExtractBlockOutlineRenderStateEvent> posted) {
		posted.set(NeoForge.EVENT_BUS.post(new ExtractBlockOutlineRenderStateEvent((LevelExtractor) (Object) this, level, pos, state, hit,
				context, translucent, highContrast, camera, render)));
	}

	/** The first of these clears the last frame's outline, before there is an event. */
	@WrapOperation(method = "extractBlockOutline", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
			target = "Lnet/minecraft/client/renderer/state/level/LevelRenderState;blockOutlineRenderState:Lnet/minecraft/client/renderer/state/level/BlockOutlineRenderState;"))
	private void fabricatedFml$keep(LevelRenderState render, BlockOutlineRenderState outline, Operation<Void> original,
			@Share("fabricatedFml$outline") LocalRef<ExtractBlockOutlineRenderStateEvent> posted) {
		ExtractBlockOutlineRenderStateEvent event = posted.get();
		if (event == null) {
			original.call(render, outline);
		} else if (!event.isCanceled()) {
			original.call(render, event.getCustomRenderers().isEmpty() ? outline : new BlockOutlineRenderState(outline.pos(),
					outline.isTranslucent(), outline.highContrast(), outline.shape(), outline.collisionShape(),
					outline.occlusionShape(), outline.interactionShape(), event.getCustomRenderers()));
		}
	}
}
