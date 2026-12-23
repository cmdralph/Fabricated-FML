package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.level.biome.BiomeSpecialEffects.GrassColorModifier;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;

/**
 * Where META-INF/enumextensions.json takes the arguments of its constants from. The game asks while it makes an enum,
 * which can be early: nothing here needs a registry until a constant is used.
 */
public final class TestEnums {
	public static final EnumProxy<GrassColorModifier> STRIPES = new EnumProxy<>(GrassColorModifier.class,
			"ffmltest:stripes", (GrassColorModifier.ColorModifier) (x, z, color) -> (int) x + 2 * (int) z + 3 * color);

	/** Of an entity that no raid of the game's brings, one in each wave. */
	public static final EnumProxy<Raid.RaiderType> RAIDER = new EnumProxy<>(Raid.RaiderType.class,
			(Supplier<EntityType<?>>) TestEnums::illusioner, new int[] {0, 1, 1, 1, 1, 1, 1, 1});

	private TestEnums() {
	}

	static EntityType<?> illusioner() {
		return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("illusioner"));
	}

	/**
	 * The mob category's arguments, told apart by their type and place: its constructor takes a short name from 26.2
	 * on, which moves all that follows by one.
	 */
	public static Object category(int index, Class<?> type) {
		if (type == String.class) {
			return index == 0 ? "ffmltest:critter" : "F";
		}
		if (type == boolean.class) {
			return true; // friendly and persistent
		}
		return index < 3 ? 7 : 96; // at most 7 in a chunk, gone from 96 blocks away
	}
}
