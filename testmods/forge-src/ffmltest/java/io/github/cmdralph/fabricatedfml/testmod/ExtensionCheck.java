package io.github.cmdralph.fabricatedfml.testmod;

import cpw.mods.modlauncher.TransformingClassLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.common.extensions.IForgeHolderSet.SerializationType;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/** What Forge adds to the game's classes, as a mod's code and its mixins find it, and the class loader mods ask about. */
final class ExtensionCheck {
	private ExtensionCheck() {
	}

	static void check(Level level) {
		Checks.run("added", level, () -> added(level));
		Checks.run("members", level, () -> {
			ItemEntity item = new ItemEntity(level, 0, 0, 0, new ItemStack(FfmlTest.TOKEN.get()));
			return ((AddedProbe) item).ffmltest$probe();
		});
		Checks.run("loader", level, ExtensionCheck::loader);
	}

	private static @Nullable String added(Level level) {
		ItemStack stick = new ItemStack(Items.STICK);
		int burns = stick.getBurnTime(RecipeType.SMELTING);
		if (burns != -1) return "a stick's stack says it burns for " + burns + " of its own, not that the game decides";
		float ice = Blocks.ICE.defaultBlockState().getFriction(level, BlockPos.ZERO, null);
		if (ice != 0.98F) return "ice's state says its friction is " + ice;
		if (!new ItemStack(Items.SHEARS).canPerformAction(ToolActions.SHEARS_DIG)
				|| stick.canPerformAction(ToolActions.SHEARS_DIG)) {
			return "shears, and only they, should dig as shears do";
		}
		CreativeModeTab tab = CreativeModeTab.builder().title(Component.literal("ffmltest")).withSearchBar(42).build();
		if (!tab.hasSearchBar() || tab.getSearchBarWidth() != 42) {
			return "a tab built with a search bar 42 wide has one: " + tab.hasSearchBar() + ", " + tab.getSearchBarWidth();
		}
		Holder<Item> token = ForgeRegistries.ITEMS.getHolder(FfmlTest.TOKEN.get()).orElseThrow();
		if (token.get() != FfmlTest.TOKEN.get()) return "the token's holder gives " + token.get();
		SerializationType two = HolderSet.direct(token, token).serializationType();
		SerializationType inline = HolderSet.direct(Holder.direct(Items.STICK)).serializationType();
		return two == SerializationType.LIST && inline == SerializationType.OBJECT ? null
				: "a set of two holders is written as " + two + " and one of an unregistered value as " + inline;
	}

	private static @Nullable String loader() {
		if (!passes(ExtensionCheck.class.getClassLoader())) {
			return "the mod's class loader, " + ExtensionCheck.class.getClassLoader() + ", doesn't pass for Forge's";
		}
		return passes(ClassLoader.getSystemClassLoader()) || passes(String.class.getClassLoader())
				? "a class loader of Java's passes for Forge's" : null;
	}

	private static boolean passes(@Nullable ClassLoader loader) {
		return loader instanceof TransformingClassLoader;
	}
}
