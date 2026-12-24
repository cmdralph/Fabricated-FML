package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraftforge.client.gui.CreativeTabsScreenPage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric API pages the creative tabs, on the game's screen. A mod that asks the screen for Forge's page gets an empty one,
 * as before Forge's screen is laid out, instead of nothing.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativePagesMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private List<CreativeTabsScreenPage> pages;

	@Shadow(remap = false)
	private CreativeTabsScreenPage currentPage;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$emptyPage(CallbackInfo ci) {
		pages = new ArrayList<>();
		currentPage = new CreativeTabsScreenPage(new ArrayList<>());
	}
}
