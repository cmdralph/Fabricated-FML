package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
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

	/** Logs what a check found on a level's side, once: it passes without a problem. */
	public static void report(String check, Level level, @Nullable String problem) {
		String side = level.isClientSide() ? "CLIENT" : "SERVER";
		if (!REPORTED.add(check + ' ' + side + ' ' + (problem == null))) {
			return;
		}
		if (problem == null) {
			LOGGER.info("[ffmltest] PASS {} {}", check, side);
		} else {
			LOGGER.error("[ffmltest] FAIL {}: {} ({})", check, problem, side);
		}
	}

	/** The line a client run without the harness, on real NeoForge, is stopped at. */
	public static void done(Level level) {
		if (level.isClientSide()) {
			LOGGER.info("[ffmltest] DONE CLIENT");
		}
	}

	/** The block and both items are found by their ids. */
	public static void registry(Level level) {
		Item blockItem = BuiltInRegistries.ITEM.getValue(id("probe"));
		String problem = null;
		if (BuiltInRegistries.BLOCK.getValue(id("probe")) != FfmlTest.PROBE.get()) {
			problem = "the block ffmltest:probe is " + BuiltInRegistries.BLOCK.getValue(id("probe"));
		} else if (!(blockItem instanceof BlockItem item && item.getBlock() == FfmlTest.PROBE.get())) {
			problem = "the item ffmltest:probe is " + blockItem;
		} else if (BuiltInRegistries.ITEM.getValue(id("token")) != FfmlTest.TOKEN.get()) {
			problem = "the item ffmltest:token is " + BuiltInRegistries.ITEM.getValue(id("token"));
		}
		report("registry", level, problem);
	}

	/** A private field and a private method that META-INF/accesstransformer.cfg opens, used as any member is. */
	public static void access(Level level) {
		ItemEntity item = new ItemEntity(level, 0, 0, 0, new ItemStack(FfmlTest.TOKEN.get()));
		item.age = 17;
		boolean mergable = item.isMergable();
		report("access", level, item.getAge() == 17 && mergable ? null
				: "after age = 17 the age is " + item.getAge() + " and isMergable() is " + mergable);
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(FfmlTest.ID, path);
	}
}
