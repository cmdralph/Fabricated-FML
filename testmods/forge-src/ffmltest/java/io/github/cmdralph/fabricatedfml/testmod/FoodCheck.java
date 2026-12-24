package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.datafixers.util.Pair;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.food.Foods;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * A food's effects, given as they are and, as Forge lets mods do, as a supplier. Forge's mods also read the food's field,
 * which holds suppliers, for the game's foods too.
 */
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
		Checks.run("food", level, () -> {
			String problem = eaten(level);
			return problem != null ? problem : unsupplied(Foods.GOLDEN_APPLE);
		});
	}

	private static @Nullable String eaten(ServerLevel level) {
		Pig pig = EntityType.PIG.create(level);
		if (pig == null) return "no pig can be made";
		pig.eat(level, new ItemStack(SNACK.get()));
		boolean supplied = pig.hasEffect(MobEffects.GLOWING);
		return supplied && pig.hasEffect(MobEffects.LUCK) ? null
				: "after the mod's food a pig has " + pig.getActiveEffects() + " and not glowing and luck";
	}

	/** Whether an entry of the food's field gives no effect when it is asked for one, as a supplier. */
	private static @Nullable String unsupplied(FoodProperties food) {
		try {
			Field effects = ObfuscationReflectionHelper.findField(FoodProperties.class, "f_38728_");
			for (Object entry : (List<?>) effects.get(food)) {
				Object given = ((Supplier<?>) ((Pair<?, ?>) entry).getFirst()).get();
				if (!(given instanceof MobEffectInstance)) return "a supplier in the field of a food's effects gives " + given;
			}
			return null;
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}
}
