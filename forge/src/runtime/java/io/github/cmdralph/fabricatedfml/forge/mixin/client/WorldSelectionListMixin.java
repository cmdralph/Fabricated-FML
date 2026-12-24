package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As Forge's initialiser: the sign Forge's list draws beside an experimental world. */
@Mixin(WorldSelectionList.class)
abstract class WorldSelectionListMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private static ResourceLocation FORGE_EXPERIMENTAL_WARNING_ICON;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$icon(CallbackInfo ci) {
		FORGE_EXPERIMENTAL_WARNING_ICON = new ResourceLocation("forge", "textures/gui/experimental_warning.png");
	}
}
