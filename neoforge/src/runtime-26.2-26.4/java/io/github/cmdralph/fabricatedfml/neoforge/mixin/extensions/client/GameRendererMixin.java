package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.MainTarget;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge makes the game's main render target as its event says, with a stencil buffer if a mod asks for one. The
 * game's renderer makes it from this version on, and its constructor stays the game's.
 */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@WrapOperation(method = "<init>", at = @At(value = "NEW", target = "(II)Lcom/mojang/blaze3d/pipeline/MainTarget;"))
	private MainTarget fabricatedFml$mainTarget(int width, int height, Operation<MainTarget> original) {
		return ClientHooks.instantiateMainTarget(width, height);
	}
}
