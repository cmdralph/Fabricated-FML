package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.Validatable;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.EventHooks;

/**
 * What NeoForge does with the loot files the game has read, where the game's method that reads them stays for Fabric
 * API's events: each table learns its id, which global loot modifiers go by, and {@code LootTableLoadEvent} may change
 * or drop it.
 */
public final class LootTables {
	private LootTables() {
	}

	/** Before Fabric API's events, so that NeoForge's see the tables with their pools still named. */
	@SuppressWarnings("unchecked")
	public static <T extends Validatable> void loaded(RegistryOps<?> ops, Map<Identifier, T> elements) {
		HolderLookup.Provider provider = CommonHooks.extractLookupProvider(ops);
		for (var iterator = elements.entrySet().iterator(); iterator.hasNext();) {
			Map.Entry<Identifier, T> element = iterator.next();
			if (element.getValue() instanceof LootTable table) {
				table.setLootTableId(element.getKey());
				LootTable loaded = EventHooks.loadLootTable(provider, element.getKey(), table);
				if (loaded == null) iterator.remove();
				else element.setValue((T) loaded);
			}
		}
	}

	/** Fabric API builds each table anew after its events, without the id. */
	public static void name(WritableRegistry<?> registry) {
		registry.listElements().forEach(reference -> {
			if (reference.value() instanceof LootTable table && table.getLootTableId() == null) {
				table.setLootTableId(reference.key().identifier());
			}
		});
	}
}
