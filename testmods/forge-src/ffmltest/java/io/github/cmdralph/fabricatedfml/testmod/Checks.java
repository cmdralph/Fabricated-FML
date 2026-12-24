package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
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
			ended(check, level, e);
			return;
		}
		report(check, level, problem);
	}

	/** Fails a check that an exception ended, and logs where it came from. */
	static void ended(String check, Level level, Throwable e) {
		LOGGER.error("[ffmltest] {} ended early", check, e);
		report(check, level, "it ended with " + e);
	}

	/** The line a run goes on to, whatever the checks found. */
	public static void done(Level level) {
		LOGGER.info("[ffmltest] DONE {}", level.isClientSide() ? "CLIENT" : "SERVER");
	}

	/** What needs nothing but a level, on either side. */
	public static void all(Level level) {
		run("registry", level, Checks::registry);
		run("access", level, () -> access(level));
		ExtensionCheck.check(level);
		EnumsCheck.check(level);
		// A client is sent the tags once it is in the level, so it asks later.
		if (!level.isClientSide()) run("tags", level, DataCheck::tagged);
		LoadingCheck.check(level);
		SubscriberCheck.check(level);
	}

	/** The block and both items are found by their ids, and what a block may need was there before the blocks. */
	private static @Nullable String registry() {
		Item blockItem = ForgeRegistries.ITEMS.getValue(FfmlTest.id("probe"));
		if (ForgeRegistries.BLOCKS.getValue(FfmlTest.id("probe")) != FfmlTest.PROBE.get()) {
			return "the block ffmltest:probe is " + ForgeRegistries.BLOCKS.getValue(FfmlTest.id("probe"));
		} else if (!(blockItem instanceof BlockItem item && item.getBlock() == FfmlTest.PROBE.get())) {
			return "the item ffmltest:probe is " + blockItem;
		} else if (ForgeRegistries.ITEMS.getValue(FfmlTest.id("token")) != FfmlTest.TOKEN.get()) {
			return "the item ffmltest:token is " + ForgeRegistries.ITEMS.getValue(FfmlTest.id("token"));
		}
		return inOrder(Registries.SOUND_EVENT, Registries.FLUID, Registries.BLOCK, Registries.ITEM) ? null
				: "the registries were filled in the order " + FfmlTest.FILLED;
	}

	private static boolean inOrder(ResourceKey<?>... registries) {
		List<Integer> places = Stream.of(registries).map(key -> FfmlTest.FILLED.indexOf(key.location())).toList();
		return !places.contains(-1) && places.equals(places.stream().sorted().toList());
	}

	/** The mixin ran and read its shadowed field, and its config's plugin could ask where the settings are. */
	public static void mixin(Level level, @Nullable String problem) {
		report("mixin", level, problem == null ? EarlyPlugin.problem() : problem);
	}

	/** A private field and a private method that META-INF/accesstransformer.cfg opens, used as any member is. */
	private static @Nullable String access(Level level) {
		ItemEntity item = new ItemEntity(level, 0, 0, 0, new ItemStack(FfmlTest.TOKEN.get()));
		item.age = 17;
		boolean mergable = item.isMergable();
		return item.getAge() == 17 && mergable ? null
				: "after age = 17 the age is " + item.getAge() + " and isMergable() is " + mergable;
	}
}
