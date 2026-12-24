package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** A food's effects, given as they are and, as Forge lets mods do, as a supplier. */
final class FoodCheck {
	private static final int TICKS = 100;
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	@SuppressWarnings("deprecation") // effect(MobEffectInstance, float) is the game's, which Forge marks for mods.
	private static final RegistryObject<Item> SNACK = ITEMS.register("snack",
			() -> new Item(new Item.Properties().food(new FoodProperties.Builder().nutrition(1).saturationMod(1)
					.effect(() -> new MobEffectInstance(MobEffects.GLOWING, TICKS), 1)
					.effect(new MobEffectInstance(MobEffects.LUCK, TICKS), 1).build())));

	private FoodCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
	}

	static void check(ServerLevel level) {
		Checks.run("food", level, () -> eaten(level));
	}

	private static @Nullable String eaten(ServerLevel level) {
		Pig pig = EntityType.PIG.create(level);
		if (pig == null) return "no pig can be made";
		pig.eat(level, new ItemStack(SNACK.get()));
		boolean supplied = pig.hasEffect(MobEffects.GLOWING);
		return supplied && pig.hasEffect(MobEffects.LUCK) ? null
				: "after the mod's food a pig has " + pig.getActiveEffects() + " and not glowing and luck";
	}
}
