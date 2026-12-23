package io.github.cmdralph.fabricatedfml.neoforge.written;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

abstract class CreativeModeTabConstructor extends CreativeModeTab {
	@SuppressWarnings("deprecation") // NeoForge gives up its own tabsImage in 26.2, and still fills it
	private CreativeModeTabConstructor(Row row, int column, Type type, Component name, Supplier<ItemStack> icon, DisplayItemsGenerator items,
			Identifier scrollerSpriteLocation, boolean hasSearchBar, int searchBarWidth, Identifier tabsImage, int labelColor, List<Identifier> tabsBefore, List<Identifier> tabsAfter) {
		super(row, column, type, name, icon, items);
		this.scrollerSpriteLocation = scrollerSpriteLocation;
		this.hasSearchBar = hasSearchBar;
		this.searchBarWidth = searchBarWidth;
		this.tabsImage = tabsImage;
		this.labelColor = labelColor;
		this.tabsBefore = List.copyOf(tabsBefore);
		this.tabsAfter = List.copyOf(tabsAfter);
	}
}
