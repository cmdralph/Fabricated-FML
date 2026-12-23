package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.event.LootTableLoadEvent;

/**
 * What NeoForge does while it reads loot tables: a file whose condition isn't met makes none, each table knows its id,
 * and {@code LootTableLoadEvent} sees it and can drop it.
 */
public final class LootCheck {
	private static final Set<Identifier> SEEN = ConcurrentHashMap.newKeySet(); // tables are read off the server's thread

	private LootCheck() {
	}

	static void loading(LootTableLoadEvent event) {
		if (!event.getName().getNamespace().equals(FfmlTest.ID)) {
			return;
		}
		SEEN.add(event.getName());
		if (event.getName().getPath().equals("dropped")) {
			event.setCanceled(true);
		}
	}

	public static void check(ServerLevel level) {
		LootTable kept = table(level, "kept");
		String problem = null;
		if (kept == LootTable.EMPTY || !id("kept").equals(kept.getLootTableId())) {
			problem = "ffmltest:kept is " + (kept == LootTable.EMPTY ? "missing" : "named " + kept.getLootTableId());
		} else if (!SEEN.contains(id("kept")) || !SEEN.contains(id("dropped"))) {
			problem = "LootTableLoadEvent saw " + SEEN;
		} else if (table(level, "dropped") != LootTable.EMPTY) {
			problem = "the table that the event cancelled is there";
		} else if (table(level, "unmet") != LootTable.EMPTY || SEEN.contains(id("unmet"))) {
			problem = "a table was made of a file whose condition isn't met";
		}
		Checks.report("loot", level, problem);
	}

	private static LootTable table(ServerLevel level, String path) {
		return level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id(path)));
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(FfmlTest.ID, path);
	}
}
