package io.github.cmdralph.fabricatedfml.forge;

import java.util.AbstractList;
import java.util.List;
import java.util.function.Supplier;

import com.mojang.datafixers.util.Pair;
import net.minecraft.world.effect.MobEffectInstance;

/**
 * The effects of a food that was given some as suppliers, as Forge lets mods do. A supplier is asked each time, as on Forge,
 * and what is added or taken here is added to or taken from the food, as in the game.
 */
public final class SuppliedEffects extends AbstractList<Pair<MobEffectInstance, Float>> {
	private final List<Pair<MobEffectInstance, Float>> held;

	private SuppliedEffects(List<Pair<MobEffectInstance, Float>> held) {
		this.held = held;
	}

	/** The food's own list, which Fabric mods change, unless it holds a supplier. */
	public static List<Pair<MobEffectInstance, Float>> of(List<Pair<MobEffectInstance, Float>> held) {
		for (int i = 0; i < held.size(); i++) {
			// The game's types don't show that an entry may hold a supplier.
			if (((Pair<?, ?>) held.get(i)).getFirst() instanceof Supplier<?>) return new SuppliedEffects(held);
		}
		return held;
	}

	@Override
	public Pair<MobEffectInstance, Float> get(int index) {
		Pair<MobEffectInstance, Float> entry = held.get(index);
		if (!(((Pair<?, ?>) entry).getFirst() instanceof Supplier<?> supplier)) return entry;
		return Pair.of((MobEffectInstance) supplier.get(), entry.getSecond());
	}

	@Override
	public int size() {
		return held.size();
	}

	@Override
	public Pair<MobEffectInstance, Float> set(int index, Pair<MobEffectInstance, Float> entry) {
		Pair<MobEffectInstance, Float> before = get(index);
		held.set(index, entry);
		return before;
	}

	@Override
	public void add(int index, Pair<MobEffectInstance, Float> entry) {
		held.add(index, entry);
	}

	@Override
	public Pair<MobEffectInstance, Float> remove(int index) {
		Pair<MobEffectInstance, Float> before = get(index);
		held.remove(index);
		return before;
	}
}
