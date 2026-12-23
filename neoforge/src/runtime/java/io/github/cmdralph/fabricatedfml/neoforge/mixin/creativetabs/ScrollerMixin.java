package io.github.cmdralph.fabricatedfml.neoforge.mixin.creativetabs;

import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A creative tab of a mod can bring its own scroller, which NeoForge's screen draws. */
@Mixin(CreativeModeInventoryScreen.class)
abstract class ScrollerMixin {
	@Shadow
	@Final
	private static Identifier SCROLLER_SPRITE;
	@Shadow
	private static CreativeModeTab selectedTab;

	// The only identifier the method keeps is the scroller's sprite.
	@ModifyVariable(method = "extractBackground", at = @At("STORE"))
	private Identifier ffml$tabScroller(Identifier sprite) {
		Identifier own = selectedTab.getScrollerSprite();
		// A tab without one answers with the game's, where the game may draw it greyed out.
		return own.equals(SCROLLER_SPRITE) ? sprite : own;
	}
}
