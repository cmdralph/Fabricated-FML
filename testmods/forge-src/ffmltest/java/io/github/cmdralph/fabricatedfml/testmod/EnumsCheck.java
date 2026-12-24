package io.github.cmdralph.fabricatedfml.testmod;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.github.cmdralph.fabricatedfml.testmod.mixin.RaidAccess;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.RecipeBookSettings;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSpecialEffects.GrassColorModifier;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * The constants the mod adds to the game's enums with Forge's create: each is there under its name, counted by its
 * enum, and does what the game's own do. A server also sends a raid its first wave.
 */
final class EnumsCheck {
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	private static final DeferredRegister<Enchantment> ENCHANTMENTS =
			DeferredRegister.create(ForgeRegistries.ENCHANTMENTS, FfmlTest.ID);
	/** Why a constant could not be made, so that the check fails and not the whole mod. */
	private static final List<String> REFUSED = new ArrayList<>();

	private static final MobCategory CRITTER = extend(
			() -> MobCategory.create("FFMLTEST_CRITTER", "ffmltest:critter", 7, true, true, 96), MobCategory.MISC);
	private static final Raid.RaiderType RAIDER = extend(() -> Raid.RaiderType.create("FFMLTEST_ILLUSIONER",
			EntityType.ILLUSIONER, new int[] {0, 1, 1, 1, 1, 1, 1, 1}), Raid.RaiderType.VINDICATOR);
	private static final EnchantmentCategory PROBING = extend(() -> EnchantmentCategory.create("FFMLTEST_PROBING",
			item -> item == FfmlTest.TOKEN.get()), EnchantmentCategory.FISHING_ROD);
	private static final Rarity SHINY = extend(() -> Rarity.create("FFMLTEST_SHINY", ChatFormatting.DARK_GREEN),
			Rarity.COMMON);
	private static final RecipeBookType SHELF = extend(() -> RecipeBookType.create("FFMLTEST_SHELF"),
			RecipeBookType.CRAFTING);
	private static final GrassColorModifier STRIPES = extend(() -> GrassColorModifier.create("FFMLTEST_STRIPES",
			"ffmltest:stripes", (x, z, color) -> (int) x + 2 * (int) z + 3 * color), GrassColorModifier.NONE);

	private static final RegistryObject<Item> JEWEL =
			ITEMS.register("jewel", () -> new Item(new Item.Properties().rarity(SHINY)));

	static {
		ENCHANTMENTS.register("probing", Probing::new);
	}

	private EnumsCheck() {
	}

	/** An enchantment of the mod's category, which the game then offers for the token. */
	private static final class Probing extends Enchantment {
		Probing() {
			super(Enchantment.Rarity.COMMON, PROBING, new EquipmentSlot[] {EquipmentSlot.MAINHAND});
		}
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		ENCHANTMENTS.register(modBus);
	}

	private static <E extends Enum<E>> E extend(Supplier<E> create, E fallback) {
		try {
			return create.get();
		} catch (RuntimeException | LinkageError e) {
			REFUSED.add(fallback.getDeclaringClass().getSimpleName() + " took no constant: " + e);
			return fallback;
		}
	}

	static void check(Level level) {
		Checks.run("enums", level, () -> problem(level));
	}

	private static @Nullable String problem(Level level) {
		if (!REFUSED.isEmpty()) {
			return String.join("; ", REFUSED);
		}
		String missing = missing();
		if (missing != null) {
			return missing;
		}
		var book = new RecipeBookSettings();
		book.setOpen(SHELF, true);
		ItemStack token = new ItemStack(FfmlTest.TOKEN.get());
		TextColor color = new ItemStack(JEWEL.get()).getDisplayName().getStyle().getColor();
		if (STRIPES.modifyColor(1, 2, 3) != 14) {
			return "the grass color modifier answers " + STRIPES.modifyColor(1, 2, 3) + ", its delegate would say 14";
		} else if (!decodes(GrassColorModifier.CODEC, "ffmltest:stripes", STRIPES)) {
			return "data can't name the grass color modifier ffmltest:stripes";
		} else if (!decodes(MobCategory.CODEC, "ffmltest:critter", CRITTER)) {
			return "data can't name the mob category ffmltest:critter";
		} else if (CRITTER.getMaxInstancesPerChunk() != 7 || !CRITTER.isFriendly() || !CRITTER.isPersistent()
				|| CRITTER.getDespawnDistance() != 96) {
			return "the mob category has " + CRITTER.getMaxInstancesPerChunk() + " a chunk and despawns at "
					+ CRITTER.getDespawnDistance();
		} else if (!book.copy().isOpen(SHELF) || book.isFiltering(SHELF) || book.isOpen(RecipeBookType.CRAFTING)) {
			return "opening the recipe book " + SHELF + " was not remembered for it alone";
		} else if (!PROBING.canEnchant(token.getItem()) || PROBING.canEnchant(Items.STICK)) {
			return "the enchantment category takes the token: " + PROBING.canEnchant(token.getItem())
					+ ", a stick: " + PROBING.canEnchant(Items.STICK);
		} else if (!TextColor.fromLegacyFormat(ChatFormatting.DARK_GREEN).equals(color)) {
			return "the name of an item of the mod's rarity is colored " + color;
		}
		return level instanceof ServerLevel server ? withMonsters(server, () -> wave(server)) : null;
	}

	/** Null if every enum finds its new constant by name and counts it among its values. */
	private static @Nullable String missing() {
		return Stream.of(missing(CRITTER, MobCategory.values(), MobCategory::valueOf),
				missing(RAIDER, Raid.RaiderType.values(), Raid.RaiderType::valueOf),
				missing(PROBING, EnchantmentCategory.values(), EnchantmentCategory::valueOf),
				missing(SHINY, Rarity.values(), Rarity::valueOf),
				missing(SHELF, RecipeBookType.values(), RecipeBookType::valueOf),
				missing(STRIPES, GrassColorModifier.values(), GrassColorModifier::valueOf))
				.filter(Objects::nonNull).findFirst().orElse(null);
	}

	private static <E extends Enum<E>> @Nullable String missing(E added, E[] values, Function<String, E> named) {
		return Arrays.asList(values).contains(added) && named.apply(added.name()) == added ? null
				: added.getDeclaringClass().getSimpleName() + " does not count or find " + added.name();
	}

	private static <T> boolean decodes(Codec<T> codec, String name, T value) {
		return codec.parse(JsonOps.INSTANCE, new JsonPrimitive(name)).result().orElse(null) == value;
	}

	/** Null if a raid's first wave brings the one raider that the added type asks for. */
	private static @Nullable String wave(ServerLevel level) {
		BlockPos center = level.getSharedSpawnPos();
		Raid raid = new Raid(Integer.MAX_VALUE, level, center);
		((RaidAccess) raid).ffmltest$spawnGroup(center);
		Set<Raider> raiders = raid.getAllRaiders();
		long supplied = raiders.stream().filter(raider -> raider.getType() == EntityType.ILLUSIONER).count();
		raiders.forEach(Raider::discard);
		raid.stop();
		return supplied == 1 ? null
				: "a raid's first wave has " + supplied + " of the illusioner that " + RAIDER + " asks for, of "
						+ raiders.size() + " raiders";
	}

	/** On peaceful, as the test worlds are, the game makes no monster. */
	static <T> T withMonsters(ServerLevel level, Supplier<T> work) {
		Difficulty before = level.getDifficulty();
		level.getServer().setDifficulty(Difficulty.NORMAL, true);
		try {
			return work.get();
		} finally {
			level.getServer().setDifficulty(before, true);
		}
	}
}
