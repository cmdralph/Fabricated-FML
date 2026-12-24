package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/** What the mod's data files may say that the game alone doesn't read: tags, conditions and ingredients. */
final class DataCheck {
	private DataCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			if (event.getRegistryKey().equals(ForgeRegistries.Keys.RECIPE_SERIALIZERS)) {
				CraftingHelper.register(FfmlTest.id("enchanted"), EnchantedIngredient.SERIALIZER);
			}
		});
	}

	/**
	 * A tag's file can take entries out again with Forge's key {@code remove}, also ones that don't exist. A tag with a
	 * folder in its name, as Forge's common tags have, keeps to itself.
	 */
	static void tags(Level level) {
		Checks.run("tags", level, () -> {
			var plain = TagKey.create(Registries.ITEM, FfmlTest.id("plain"));
			boolean kept = new ItemStack(Items.STICK).is(plain) && new ItemStack(FfmlTest.TOKEN.get()).is(plain);
			boolean removed = !new ItemStack(Items.BOWL).is(plain);
			if (!kept || !removed) {
				return "#ffmltest:plain " + (kept ? "holds" : "lacks") + " what it lists and " + (removed ? "lacks" : "holds")
						+ " what it removes";
			}
			// The file of the one takes the bowl out again, the file of the other, whose name ends the same, only lists it.
			var nested = TagKey.create(Registries.ITEM, FfmlTest.id("nested/pair"));
			var flat = TagKey.create(Registries.ITEM, FfmlTest.id("pair"));
			if (!new ItemStack(Items.STICK).is(nested) || new ItemStack(Items.BOWL).is(nested)) {
				return "#ffmltest:nested/pair doesn't hold the stick and lack the bowl, which it removes";
			}
			return new ItemStack(Items.BOWL).is(flat) ? null : "#ffmltest:pair lost the bowl that another tag removes";
		});
	}

	static void check(ServerLevel level) {
		Checks.run("recipes", level, () -> recipes(level));
		Checks.run("advancement", level, () -> advancement(level));
	}

	private static @Nullable Recipe<?> recipe(ServerLevel level, String name) {
		return level.getRecipeManager().byKey(FfmlTest.id(name)).orElse(null);
	}

	private static Ingredient ingredient(ServerLevel level, String name) {
		Recipe<?> recipe = recipe(level, name);
		if (recipe == null) throw new IllegalStateException("there is no recipe ffmltest:" + name);
		return recipe.getIngredients().get(0);
	}

	private static @Nullable String recipes(ServerLevel level) {
		if (recipe(level, "with") == null) return "a recipe whose condition holds is not there";
		if (recipe(level, "without") != null) return "a recipe whose condition does not hold is there";
		Recipe<?> chosen = recipe(level, "chosen");
		if (chosen == null || !chosen.getResultItem(level.registryAccess()).is(Items.BOWL)) {
			return "forge:conditional should give the second recipe, whose result is a bowl, and gave "
					+ (chosen == null ? null : chosen.getResultItem(level.registryAccess()));
		}
		Ingredient tagged = ingredient(level, "tagged");
		if (!tagged.test(charged(2)) || tagged.test(charged(1)) || tagged.test(new ItemStack(FfmlTest.TOKEN.get()))) {
			return "a forge:partial_nbt ingredient takes a charge of 2: " + tagged.test(charged(2)) + ", of 1: "
					+ tagged.test(charged(1));
		}
		Ingredient enchanted = ingredient(level, "enchanted");
		ItemStack sword = new ItemStack(Items.IRON_SWORD);
		if (enchanted.test(sword)) return "the mod's ingredient takes a plain sword";
		sword.enchant(Enchantments.SHARPNESS, 1);
		return enchanted.test(sword) ? null : "the mod's ingredient refuses an enchanted sword";
	}

	private static ItemStack charged(int charge) {
		ItemStack stack = new ItemStack(FfmlTest.TOKEN.get());
		CompoundTag tag = stack.getOrCreateTag();
		tag.putInt("charge", charge);
		tag.putInt("other", 1);
		return stack;
	}

	private static @Nullable String advancement(ServerLevel level) {
		var advancements = level.getServer().getAdvancements();
		for (String there : new String[] {"with", "chosen"}) {
			if (advancements.getAdvancement(FfmlTest.id(there)) == null) {
				return "the advancement ffmltest:" + there + ", whose conditions hold, is not there";
			}
		}
		return advancements.getAdvancement(FfmlTest.id("without")) == null ? null
				: "an advancement whose condition does not hold is there";
	}
}
