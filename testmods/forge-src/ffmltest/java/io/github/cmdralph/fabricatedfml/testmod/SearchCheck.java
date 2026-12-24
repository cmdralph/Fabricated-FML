package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.searchtree.SearchRegistry;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.CreativeModeTabSearchRegistry;
import org.jetbrains.annotations.Nullable;

/** The mod's creative tab: its entries are in the order the mod put them in, and its search bar finds them. */
final class SearchCheck {
	private SearchCheck() {
	}

	static void register() {
		ClientChecks.once("search", SearchCheck::search);
	}

	/** The creative screen fills the tabs and their searches when it is made; it is not shown. */
	private static @Nullable String search(Minecraft minecraft, ClientLevel level) {
		AbstractContainerMenu menu = minecraft.player.containerMenu;
		new CreativeModeInventoryScreen(minecraft.player, level.enabledFeatures(), false);
		minecraft.player.containerMenu = menu;
		CreativeModeTab tab = Content.SEARCHED.get();
		List<Item> shown = tab.getDisplayItems().stream().map(ItemStack::getItem).toList();
		List<Item> wanted = List.of(Content.STICKY.get(), FfmlTest.PROBE_ITEM.get(), FfmlTest.TOKEN.get());
		if (!shown.equals(wanted)) {
			return "the mod's tab shows " + shown + ", not " + wanted;
		}
		SearchRegistry.Key<ItemStack> key = CreativeModeTabSearchRegistry.getNameSearchKey(tab);
		if (key == null) {
			return "the mod's tab has no search bar";
		}
		List<ItemStack> found = minecraft.getSearchTree(key).search("sticky");
		return found.stream().anyMatch(stack -> stack.is(Content.STICKY.get())) ? null : "the search of the mod's tab found " + found;
	}
}
