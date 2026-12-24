package io.github.cmdralph.fabricatedfml.forge.mixin.creativetabs;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A Forge mod's creative tab may bring its own pictures. Forge's screen draws the tabs in methods that stay the game's, for
 * Fabric API to page them, so they are asked here. Its search bar and its colors come from Forge's other methods.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeScreenMixin {
	@Shadow
	private static CreativeModeTab selectedTab;

	@ModifyArg(method = "renderBg", index = 0, at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"))
	private ResourceLocation ffml$background(ResourceLocation background) {
		return selectedTab.getBackgroundLocation();
	}

	@ModifyArg(method = "renderBg", index = 0, at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"))
	private ResourceLocation ffml$scroller(ResourceLocation tabs) {
		return selectedTab.getTabsImage();
	}

	@ModifyArg(method = "renderTabButton", index = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V"))
	private ResourceLocation ffml$button(ResourceLocation tabs, @Local(argsOnly = true) CreativeModeTab tab) {
		return tab.getTabsImage();
	}
}
