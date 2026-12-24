package io.github.cmdralph.fabricatedfml.forge.mixin.creativetabs;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.searchtree.SearchRegistry;
import net.minecraft.client.searchtree.SearchTree;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.CreativeModeTabSearchRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What a Forge mod's creative tab brings for itself: its own pictures, the colors of its title and of its slots, and a
 * search bar. The game's screen stays, for Fabric API to page, so it is asked here.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeScreenMixin extends AbstractContainerScreen<CreativeModeInventoryScreen.ItemPickerMenu> {
	@Shadow
	private static CreativeModeTab selectedTab;

	@Shadow
	private EditBox searchBox;

	private CreativeScreenMixin() {
		super(null, null, null);
	}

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

	@ModifyConstant(method = "renderLabels", constant = @Constant(intValue = 4210752))
	private int ffml$titleColor(int color) {
		return selectedTab.getLabelColor();
	}

	@Inject(method = "selectTab", at = @At("TAIL"))
	private void ffml$selected(CreativeModeTab tab, CallbackInfo ci) {
		slotColor = tab.getSlotColor();
		if (!tab.hasSearchBar()) return;
		searchBox.setWidth(tab.getSearchBarWidth());
		// Ends where the game's does, whatever its width.
		searchBox.setX(leftPos + 82 + 89 - searchBox.getWidth());
	}

	/** The game asks whether a tab is the search tab where Forge asks whether it has a search bar. */
	@WrapOperation(method = {"charTyped", "keyPressed", "refreshCurrentTabContents"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/CreativeModeTab;getType()Lnet/minecraft/world/item/CreativeModeTab$Type;"))
	private CreativeModeTab.Type ffml$searchBar(CreativeModeTab tab, Operation<CreativeModeTab.Type> original) {
		return tab.hasSearchBar() ? CreativeModeTab.Type.SEARCH : original.call(tab);
	}

	// The other calls of these two ask what kind of tab it is, which stays.
	@WrapOperation(method = "selectTab", at = @At(value = "INVOKE", ordinal = 4,
			target = "Lnet/minecraft/world/item/CreativeModeTab;getType()Lnet/minecraft/world/item/CreativeModeTab$Type;"))
	private CreativeModeTab.Type ffml$showSearchBar(CreativeModeTab tab, Operation<CreativeModeTab.Type> original) {
		return tab.hasSearchBar() ? CreativeModeTab.Type.SEARCH : original.call(tab);
	}

	@WrapOperation(method = "getTooltipFromContainerItem", at = {
			@At(value = "INVOKE", ordinal = 1,
					target = "Lnet/minecraft/world/item/CreativeModeTab;getType()Lnet/minecraft/world/item/CreativeModeTab$Type;"),
			@At(value = "INVOKE", ordinal = 2,
					target = "Lnet/minecraft/world/item/CreativeModeTab;getType()Lnet/minecraft/world/item/CreativeModeTab$Type;")})
	private CreativeModeTab.Type ffml$searchTooltip(CreativeModeTab tab, Operation<CreativeModeTab.Type> original) {
		return tab.hasSearchBar() ? CreativeModeTab.Type.SEARCH : original.call(tab);
	}

	/** A mod's tab searches what is in it, with a tree of its own. */
	@WrapOperation(method = "refreshSearchResults", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;getSearchTree(Lnet/minecraft/client/searchtree/SearchRegistry$Key;)Lnet/minecraft/client/searchtree/SearchTree;"))
	private SearchTree<ItemStack> ffml$tabTree(Minecraft minecraft, SearchRegistry.Key<ItemStack> key,
			Operation<SearchTree<ItemStack>> original) {
		if (selectedTab == CreativeModeTabs.searchTab()) return original.call(minecraft, key);
		return original.call(minecraft, key == SearchRegistry.CREATIVE_TAGS
				? CreativeModeTabSearchRegistry.getTagSearchKey(selectedTab)
				: CreativeModeTabSearchRegistry.getNameSearchKey(selectedTab));
	}
}
