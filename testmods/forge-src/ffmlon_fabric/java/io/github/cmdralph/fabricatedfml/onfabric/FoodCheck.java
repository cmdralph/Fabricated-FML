package io.github.cmdralph.fabricatedfml.onfabric;

import com.mojang.datafixers.util.Pair;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.food.Foods;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** A food's effects as Fabric mods use them: they add to the list that the getter hands out, and read the field. */
@SuppressWarnings("deprecation") // getEffects is the game's, which Forge marks for mods.
final class FoodCheck {
	private FoodCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class,
				event -> OnFabric.report("food", problem()));
	}

	private static @Nullable String problem() {
		Pair<MobEffectInstance, Float> added = Pair.of(new MobEffectInstance(MobEffects.GLOWING, 1), 1.0F);
		Foods.APPLE.getEffects().add(added);
		boolean kept = Foods.APPLE.getEffects().remove(added);
		if (!kept) return "an effect added to the apple's list is gone";
		try {
			for (Field field : FoodProperties.class.getDeclaredFields()) {
				if (Modifier.isStatic(field.getModifiers()) || !List.class.isAssignableFrom(field.getType())) continue;
				field.setAccessible(true);
				for (Object each : (List<?>) field.get(Foods.GOLDEN_APPLE)) {
					Object first = ((Pair<?, ?>) each).getFirst();
					if (!(first instanceof MobEffectInstance)) return "the golden apple's field holds " + first + " for an effect";
				}
				return null;
			}
			return "a food has no list";
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}
}
