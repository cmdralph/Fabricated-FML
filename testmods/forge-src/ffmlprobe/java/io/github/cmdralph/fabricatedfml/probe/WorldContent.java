package io.github.cmdralph.fabricatedfml.probe;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraftforge.registries.ForgeRegistries;

/** What the mods have changed in the world a server makes: its entities' attributes, villagers, dimensions and names. */
final class WorldContent {
	private final MinecraftServer server;
	private final Findings findings;

	WorldContent(MinecraftServer server, Findings findings) {
		this.server = server;
		this.findings = findings;
	}

	void list() {
		findings.guard("attributes", this::attributes);
		findings.guard("biomes", () -> new WorldGen(server, findings).biomes());
		findings.guard("structures", () -> new WorldGen(server, findings).structures());
		findings.guard("dimensions", this::dimensions);
		findings.guard("trades", this::trades);
		findings.guard("translations", () -> Translations.list(findings));
	}

	/** Of a mod's entities all attributes; of the game's those that are a mod's. */
	private void attributes() {
		for (EntityType<?> type : ForgeRegistries.ENTITY_TYPES) {
			if (!DefaultAttributes.hasSupplier(type)) {
				continue;
			}
			ResourceLocation entity = ForgeRegistries.ENTITY_TYPES.getKey(type);
			findings.guard("attributes of " + entity, () -> {
				@SuppressWarnings("unchecked")
				AttributeSupplier supplier = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type);
				Map<String, String> values = new TreeMap<>();
				for (Attribute attribute : ForgeRegistries.ATTRIBUTES) {
					ResourceLocation id = ForgeRegistries.ATTRIBUTES.getKey(attribute);
					if ((Findings.wanted(entity) || Findings.wanted(id)) && supplier.hasAttribute(attribute)) {
						values.put(id.toString(), String.valueOf(supplier.getBaseValue(attribute)));
					}
				}
				findings.put("attributes", entity.toString(), values);
			});
		}
	}

	private void dimensions() {
		findings.list("dimensions", server.levelKeys().stream().map(ResourceKey::location).filter(Findings::wanted)
				.map(ResourceLocation::toString).collect(Collectors.toList()));
	}

	/**
	 * How many trades each villager has at each level, and which of them are of a mod's classes. The offers are not made:
	 * making one can search the world for a structure.
	 */
	private void trades() {
		for (Map.Entry<VillagerProfession, Int2ObjectMap<VillagerTrades.ItemListing[]>> entry : VillagerTrades.TRADES.entrySet()) {
			ResourceLocation id = ForgeRegistries.VILLAGER_PROFESSIONS.getKey(entry.getKey());
			findings.guard("trades of " + id, () -> trades(String.valueOf(id), entry.getValue()));
		}
		findings.guard("trades of the wandering trader",
				() -> trades("minecraft:wandering_trader", VillagerTrades.WANDERING_TRADER_TRADES));
	}

	private void trades(String trader, Int2ObjectMap<VillagerTrades.ItemListing[]> levels) {
		Map<String, List<String>> found = new TreeMap<>();
		for (Int2ObjectMap.Entry<VillagerTrades.ItemListing[]> level : levels.int2ObjectEntrySet()) {
			List<String> listed = new ArrayList<>();
			listed.add(level.getValue().length + " trades");
			for (VillagerTrades.ItemListing listing : level.getValue()) {
				String name = findings.clean(listing.getClass().getName());
				if (!name.startsWith("<game class>") && !name.startsWith("net.minecraftforge.")) {
					listed.add(name);
				}
			}
			listed.sort(null);
			found.put(String.valueOf(level.getIntKey()), listed);
		}
		findings.put("trades", trader, found);
	}
}
