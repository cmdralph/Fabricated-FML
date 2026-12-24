package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game's constructor fills what Forge's tab screen reads, with the values of Forge's builder. */
@Mixin(CreativeModeTab.class)
abstract class CreativeModeTabMixin {
	@Shadow
	@Final
	private CreativeModeTab.Type type;

	@Shadow
	private String backgroundSuffix;

	@Shadow
	public ResourceLocation backgroundLocation;

	@Shadow
	@Final
	@Mutable
	public boolean hasSearchBar;

	@Shadow
	@Final
	@Mutable
	public int searchBarWidth;

	@Shadow
	@Final
	@Mutable
	public int labelColor;

	@Shadow
	@Final
	@Mutable
	public int slotColor;

	@Shadow
	@Final
	@Mutable
	public ResourceLocation tabsImage;

	@Shadow
	@Final
	@Mutable
	public List<ResourceLocation> tabsBefore;

	@Shadow
	@Final
	@Mutable
	public List<ResourceLocation> tabsAfter;

	@Inject(method = "<init>(Lnet/minecraft/world/item/CreativeModeTab$Row;ILnet/minecraft/world/item/CreativeModeTab$Type;Lnet/minecraft/network/chat/Component;Ljava/util/function/Supplier;Lnet/minecraft/world/item/CreativeModeTab$DisplayItemsGenerator;)V",
			at = @At("TAIL"))
	private void ffml$forgeFields(CreativeModeTab.Row row, int column, CreativeModeTab.Type kind, Component name, Supplier<ItemStack> icon,
			CreativeModeTab.DisplayItemsGenerator items, CallbackInfo callback) {
		hasSearchBar = type == CreativeModeTab.Type.SEARCH;
		searchBarWidth = 89;
		labelColor = 4210752;
		slotColor = -2130706433;
		tabsImage = new ResourceLocation("textures/gui/container/creative_inventory/tabs.png");
		tabsBefore = List.of();
		tabsAfter = List.of();
	}

	/** Null for a tab of that constructor, whose background the game's builder names only afterwards. */
	@Inject(method = "getBackgroundLocation", at = @At("HEAD"), cancellable = true)
	private void ffml$gameBackground(CallbackInfoReturnable<ResourceLocation> callback) {
		if (backgroundLocation == null) {
			callback.setReturnValue(new ResourceLocation("textures/gui/container/creative_inventory/tab_" + backgroundSuffix));
		}
	}
}
