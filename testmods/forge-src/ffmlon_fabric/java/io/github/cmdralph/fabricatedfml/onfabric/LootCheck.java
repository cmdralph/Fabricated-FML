package io.github.cmdralph.fabricatedfml.onfabric;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import net.minecraft.world.level.storage.loot.Deserializers;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** A Fabric mod reads a loot table of its own, on a server that runs and while the game's tables are being changed. */
final class LootCheck {
	private static final String EVENTS = "net.fabricmc.fabric.api.loot.v2.LootTableEvents";
	private static final Gson GSON = Deserializers.createLootTableSerializer().create();
	private static final String POOL = "{%s\"rolls\": 1, \"entries\": [{\"type\": \"minecraft:item\", \"name\": \"minecraft:stone\"}]}";
	private static final String TABLE = "{\"type\": \"minecraft:block\", \"pools\": ["
			+ POOL.formatted("") + ", " + POOL.formatted("") + ", " + POOL.formatted("\"name\": \"own\", ") + "]}";

	private static boolean changed;
	private static @Nullable String whileChanging;

	private LootCheck() {
	}

	static void register() {
		FabricApi.listen(EVENTS, "MODIFY", EVENTS + "$Modify", arguments -> {
			if (changed) return;
			changed = true;
			whileChanging = problem();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> {
			String problem = changed ? whileChanging : "Fabric API's event for loot tables never came";
			OnFabric.report("loot", problem == null ? problem() : "while tables are changed: " + problem);
		});
	}

	private static @Nullable String problem() {
		try {
			return GSON.fromJson(TABLE, LootTable.class).getPool("own") == null ? "a pool lost its name" : null;
		} catch (JsonParseException | NullPointerException | IllegalStateException e) {
			return "a table can't be read: " + e;
		}
	}
}
