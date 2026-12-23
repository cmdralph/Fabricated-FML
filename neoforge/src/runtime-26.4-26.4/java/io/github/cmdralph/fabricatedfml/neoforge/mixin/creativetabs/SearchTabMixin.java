package io.github.cmdralph.fabricatedfml.neoforge.mixin.creativetabs;

import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A creative tab of a mod with a search bar of its own. The game's screen, which stays for Fabric API's pages, searches
 * again after typing in its search tab only.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class SearchTabMixin {
	@Shadow
	private static CreativeModeTab selectedTab;

	@Shadow
	private void refreshSearchResults() {
		throw new AssertionError();
	}

	@WrapOperation(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/EditBox;setResponder(Ljava/util/function/Consumer;)V"))
	private void ffml$typing(EditBox box, Consumer<String> responder, Operation<Void> original) {
		original.call(box, responder.andThen(value -> {
			if (selectedTab.getType() != CreativeModeTab.Type.SEARCH && selectedTab.hasSearchBar()) refreshSearchResults();
		}));
	}
}
