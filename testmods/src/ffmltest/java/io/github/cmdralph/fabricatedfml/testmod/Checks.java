package io.github.cmdralph.fabricatedfml.testmod;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.RecipeBookSettings;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DeathMessageType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.neoforged.fml.classloading.transformation.TransformingClassLoader;
import net.neoforged.neoforge.common.damagesource.IDeathMessageProvider;
import net.neoforged.neoforge.common.damagesource.IScalingFunction;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The log lines ci/checks.tsv reads, and the checks that need only a level. */
public final class Checks {
	/** How long a client stays in a world until the mod's checks there are over: 12 seconds. */
	public static final int CLIENT_TICKS = 240;

	private static final Logger LOGGER = LoggerFactory.getLogger(FfmlTest.ID);
	private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

	private Checks() {
	}

	private static boolean passesForNeoForges(@Nullable ClassLoader loader) {
		return loader instanceof TransformingClassLoader;
	}

	/** Logs what a check found on a level's side, once: it passes without a problem. */
	public static void report(String check, Level level, @Nullable String problem) {
		report(check, level.isClientSide() ? "CLIENT" : "SERVER", problem);
	}

	static void report(String check, String side, @Nullable String problem) {
		if (!REPORTED.add(check + ' ' + side + ' ' + (problem == null))) {
			return;
		}
		if (problem == null) {
			LOGGER.info("[ffmltest] PASS {} {}", check, side);
		} else {
			LOGGER.error("[ffmltest] FAIL {}: {} ({})", check, problem, side);
		}
	}

	/** Makes a check and reports what it found. One that ends with an exception fails and leaves the others to run. */
	static void run(String check, Level level, Supplier<@Nullable String> work) {
		String problem;
		try {
			problem = work.get();
		} catch (RuntimeException | LinkageError e) {
			LOGGER.error("[ffmltest] {} ended early", check, e);
			problem = "it ended with " + e;
		}
		report(check, level, problem);
	}

	/** The line a run goes on to, whatever the checks found. */
	public static void done(Level level) {
		LOGGER.info("[ffmltest] DONE {}", level.isClientSide() ? "CLIENT" : "SERVER");
	}

	/** The block and both items are found by their ids, and what a block may need was there before the blocks. */
	public static void registry(Level level) {
		Item blockItem = BuiltInRegistries.ITEM.getValue(id("probe"));
		String problem = null;
		if (BuiltInRegistries.BLOCK.getValue(id("probe")) != FfmlTest.PROBE.get()) {
			problem = "the block ffmltest:probe is " + BuiltInRegistries.BLOCK.getValue(id("probe"));
		} else if (!(blockItem instanceof BlockItem item && item.getBlock() == FfmlTest.PROBE.get())) {
			problem = "the item ffmltest:probe is " + blockItem;
		} else if (BuiltInRegistries.ITEM.getValue(id("token")) != FfmlTest.TOKEN.get()) {
			problem = "the item ffmltest:token is " + BuiltInRegistries.ITEM.getValue(id("token"));
		} else if (!inOrder(Registries.SOUND_EVENT, Registries.FLUID, Registries.BLOCK, Registries.ITEM)) {
			problem = "the registries were filled in the order " + FfmlTest.FILLED;
		}
		report("registry", level, problem);
	}

	/** The mixin ran and read its shadowed field, and its config's plugin could ask where the settings are. */
	public static void mixin(Level level, @Nullable String problem) {
		report("mixin", level, problem == null ? EarlyPlugin.problem() : problem);
	}

	private static boolean inOrder(ResourceKey<?>... registries) {
		List<Integer> places = Stream.of(registries).map(FfmlTest.FILLED::indexOf).toList();
		return !places.contains(-1) && places.equals(places.stream().sorted().toList());
	}

	/** A private field and a private method that META-INF/accesstransformer.cfg opens, used as any member is. */
	public static void access(Level level) {
		ItemEntity item = new ItemEntity(level, 0, 0, 0, new ItemStack(FfmlTest.TOKEN.get()));
		item.age = 17;
		boolean mergable = item.isMergable();
		report("access", level, item.getAge() == 17 && mergable ? null
				: "after age = 17 the age is " + item.getAge() + " and isMergable() is " + mergable);
	}

	/** Members NeoForge adds to the game's classes: a constructor, a method and what they return. */
	public static void added(Level level) {
		var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
		String problem = null;
		if (buffer.getConnectionType() != ConnectionType.NEOFORGE) {
			problem = "a buffer made for NEOFORGE says " + buffer.getConnectionType();
		} else if (DamageScaling.ALWAYS.getScalingFunction() != IScalingFunction.DEFAULT) {
			problem = "ALWAYS scales damage with " + DamageScaling.ALWAYS.getScalingFunction();
		} else if (DeathMessageType.DEFAULT.getMessageFunction() != IDeathMessageProvider.DEFAULT) {
			problem = "DEFAULT words deaths with " + DeathMessageType.DEFAULT.getMessageFunction();
		}
		report("added", level, problem);
	}

	/** A tag's file can take entries out again with NeoForge's key {@code remove}, also ones that don't exist. */
	public static void tags(Level level) {
		var plain = TagKey.create(Registries.ITEM, id("plain"));
		boolean kept = new ItemStack(Items.STICK).is(plain) && new ItemStack(FfmlTest.TOKEN.get()).is(plain);
		boolean removed = !new ItemStack(Items.BOWL).is(plain);
		report("tags", level, kept && removed ? null
				: "#ffmltest:plain " + (kept ? "holds" : "lacks") + " what it lists and " + (removed ? "lacks" : "holds") + " what it removes");
	}

	/** A mod's mixin finds what NeoForge adds to the game's classes, as mixins on NeoForge do. */
	public static void members(Level level) {
		ItemEntity item = new ItemEntity(level, 0, 0, 0, new ItemStack(FfmlTest.TOKEN.get()));
		report("members", level, ((AddedProbe) item).ffmltest$probe());
		report("loader", level, passesForNeoForges(Checks.class.getClassLoader()) ? passesForNeoForges(ClassLoader.getSystemClassLoader())
				|| passesForNeoForges(String.class.getClassLoader()) ? "a class loader of Java's passes for NeoForge's" : null
				: "the mod's class loader, " + Checks.class.getClassLoader() + ", doesn't pass for NeoForge's");
	}

	/**
	 * The constants that META-INF/enumextensions.json adds to the game's enums: each is there under its name, counted
	 * by its enum, and does what the game's own do. A server also sends a raid its first wave.
	 */
	public static void enums(Level level) {
		var stripes = BiomeSpecialEffects.GrassColorModifier.valueOf("FFMLTEST_STRIPES");
		var critter = MobCategory.valueOf("FFMLTEST_CRITTER");
		var shelf = RecipeBookType.valueOf("FFMLTEST_SHELF");
		var raider = Raid.RaiderType.valueOf("FFMLTEST_ILLUSIONER");
		var books = RecipeBookType.getExtensionInfo();
		var book = new RecipeBookSettings();
		book.setOpen(shelf, true);
		String problem = null;
		if (stripes != TestEnums.STRIPES.getValue() || raider != TestEnums.RAIDER.getValue()) {
			problem = "the EnumProxy fields hold " + TestEnums.STRIPES.getValue() + " and " + TestEnums.RAIDER.getValue();
		} else if (!books.extended() || books.vanillaCount() >= books.totalCount()
				|| books.totalCount() != RecipeBookType.values().length) {
			problem = "of " + RecipeBookType.values().length + " recipe book types the enum says " + books;
		} else if (stripes.modifyColor(1, 2, 3) != 14) {
			problem = "the grass color modifier answers " + stripes.modifyColor(1, 2, 3) + ", its delegate would say 14";
		} else if (!decodes(BiomeSpecialEffects.GrassColorModifier.CODEC, "ffmltest:stripes", stripes)) {
			problem = "data can't name the grass color modifier ffmltest:stripes";
		} else if (!decodes(MobCategory.CODEC, "ffmltest:critter", critter)) {
			problem = "data can't name the mob category ffmltest:critter";
		} else if (critter.getMaxInstancesPerChunk() != 7 || !critter.isFriendly() || !critter.isPersistent()
				|| critter.getDespawnDistance() != 96) {
			problem = "the mob category has " + critter.getMaxInstancesPerChunk() + " a chunk and despawns at "
					+ critter.getDespawnDistance();
		} else if (!book.copy().isOpen(shelf) || book.isFiltering(shelf) || book.isOpen(RecipeBookType.CRAFTING)) {
			problem = "opening the recipe book " + shelf + " was not remembered for it alone";
		} else if (level instanceof ServerLevel server) {
			problem = withMonsters(server, () -> wave(server, raider));
		}
		report("enums", level, problem);
	}

	private static <T> boolean decodes(Codec<T> codec, String name, T value) {
		return codec.parse(JsonOps.INSTANCE, new JsonPrimitive(name)).result().orElse(null) == value;
	}

	/** Null if a raid's first wave brings the one raider that the added type asks for. */
	private static @Nullable String wave(ServerLevel level, Raid.RaiderType added) {
		BlockPos center = level.getRespawnData().pos();
		Raid raid = new Raid(center, Difficulty.NORMAL);
		raid.spawnGroup(level, center);
		Set<Raider> raiders = raid.getAllRaiders();
		long supplied = raiders.stream().filter(raider -> raider.getType() == TestEnums.illusioner()).count();
		raiders.forEach(Raider::discard);
		raid.stop();
		return supplied == 1 ? null
				: "a raid's first wave has " + supplied + " of the illusioner that " + added + " asks for, of "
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

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(FfmlTest.ID, path);
	}
}
