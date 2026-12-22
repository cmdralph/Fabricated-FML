package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Function;
import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Creative tabs are made by NeoForge's constructor, or by the factory a mod gives. */
@Mixin(CreativeModeTab.Builder.class)
abstract class CreativeModeTabBuilderMixin {
	private static final Identifier CREATIVE_ITEM_SEARCH_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/container/creative_inventory/tab_item_search.png");

	/** Up to 26.2 only. */
	public Identifier tabsImage = Identifier.withDefaultNamespace("textures/gui/container/creative_inventory/tabs.png");
	public Function<CreativeModeTab.Builder, CreativeModeTab> tabFactory = CreativeModeTab::new;

	@WrapOperation(method = "build", at = @At(value = "NEW", target = "net/minecraft/world/item/CreativeModeTab"))
	private CreativeModeTab ffml$make(CreativeModeTab.Row row, int column, CreativeModeTab.Type type, Component name,
			Supplier<ItemStack> icon, CreativeModeTab.DisplayItemsGenerator items, Operation<CreativeModeTab> original) {
		return tabFactory.apply((CreativeModeTab.Builder) (Object) this);
	}
}
