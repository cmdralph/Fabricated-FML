package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What NeoForge's constructors of a creative tab set. A first value here would be set again after them, so the game's own
 * constructor gets the defaults by itself.
 */
@Mixin(CreativeModeTab.class)
abstract class CreativeModeTabMixin {
	private static final Identifier SCROLLER_SPRITE = Identifier.withDefaultNamespace("container/creative_inventory/scroller");
	private static final Identifier SCROLLER_DISABLED_SPRITE = Identifier.withDefaultNamespace("container/creative_inventory/scroller_disabled");

	public Identifier scrollerSpriteLocation;
	public boolean hasSearchBar;
	public int searchBarWidth;
	/** Up to 26.2 only. */
	public Identifier tabsImage;
	public int labelColor;
	public List<Identifier> tabsBefore;
	public List<Identifier> tabsAfter;

	@Inject(method = "<init>(Lnet/minecraft/world/item/CreativeModeTab$Row;ILnet/minecraft/world/item/CreativeModeTab$Type;Lnet/minecraft/network/chat/Component;"
			+ "Ljava/util/function/Supplier;Lnet/minecraft/world/item/CreativeModeTab$DisplayItemsGenerator;)V", at = @At("TAIL"))
	private void ffml$defaults(CallbackInfo info) {
		searchBarWidth = 89;
		tabsImage = Identifier.withDefaultNamespace("textures/gui/container/creative_inventory/tabs.png");
		labelColor = 0xFF404040;
		tabsBefore = List.of();
		tabsAfter = List.of();
	}
}
