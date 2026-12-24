package io.github.cmdralph.fabricatedfml.forge.mixin.screen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The open screen is drawn the way Forge draws it: the screens layered under it first, and each of them between the events
 * before and after it. The layers are private to Forge, so its method draws the open screen too. The priority keeps what
 * Fabric API does around the game's call outside all of it.
 */
@Mixin(value = GameRenderer.class, priority = 500)
abstract class GameRendererMixin {
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/Screen;renderWithTooltip(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
	private void ffml$drawScreen(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float partialTick, Operation<Void> original) {
		ForgeHooksClient.drawScreen(screen, graphics, mouseX, mouseY, partialTick);
	}

	@ModifyArg(method = "render", index = 5, at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;setOrtho(FFFFFF)Lorg/joml/Matrix4f;"))
	private float ffml$farPlane(float far) {
		return far + ffml$extraDepth();
	}

	@ModifyArg(method = "render", index = 2, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
	private float ffml$cameraDistance(float z) {
		return z - ffml$extraDepth();
	}

	/**
	 * Each layer draws further forward than the one under it. The game's depth holds one layer; only more of them than that
	 * move the far plane, so that nothing else of what is drawn is clipped differently.
	 */
	@Unique
	private static float ffml$extraDepth() {
		return Math.max(ForgeHooksClient.getGuiFarPlane() - 21000.0F, 0.0F);
	}
}
