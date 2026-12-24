package io.github.cmdralph.fabricatedfml.probe;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;
import net.minecraftforge.registries.tags.ITagManager;

/**
 * What the mods have put into registries and tags: those the game has, built in or from data packs, those of Forge's that
 * the game's don't include, and the loot files, which are no registry in this version.
 */
final class RegistryContent {
	private final MinecraftServer server;
	private final Findings findings;

	RegistryContent(MinecraftServer server, Findings findings) {
		this.server = server;
		this.findings = findings;
	}

	void list() {
		Map<ResourceLocation, Registry<?>> game = new TreeMap<>();
		server.registryAccess().registries().forEach(entry -> game.put(entry.key().location(), entry.value()));
		game.forEach((id, registry) -> findings.guard("registry " + id, () -> ofTheGame(id, registry)));
		for (ResourceLocation id : new TreeMap<>(RegistryManager.ACTIVE.takeSnapshot(false)).keySet()) {
			if (!game.containsKey(id)) {
				findings.guard("registry " + id, () -> ofForge(id, RegistryManager.ACTIVE.getRegistry(id)));
			}
		}
		findings.guard("loot tables", () -> loot("minecraft:loot_table", LootDataType.TABLE));
		findings.guard("predicates", () -> loot("minecraft:predicate", LootDataType.PREDICATE));
		findings.guard("item modifiers", () -> loot("minecraft:item_modifier", LootDataType.MODIFIER));
		findings.guard("loot modifiers", () -> new LootModifiers(findings).list());
	}

	private <T> void ofTheGame(ResourceLocation id, Registry<T> registry) {
		entries(id, registry.keySet().stream());
		registry.getTags().forEach(tag -> tag(id, tag.getFirst().location(),
				tag.getSecond().stream().flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::location)));
	}

	private <T> void ofForge(ResourceLocation id, ForgeRegistry<T> registry) {
		entries(id, registry.getKeys().stream());
		ITagManager<T> tags = registry.tags();
		if (tags != null) {
			tags.stream().forEach(tag -> tag(id, tag.getKey().location(), tag.stream().map(registry::getKey)));
		}
	}

	private void entries(ResourceLocation registry, Stream<ResourceLocation> keys) {
		List<String> ids = keys.filter(Findings::wanted).map(ResourceLocation::toString).sorted().toList();
		if (!ids.isEmpty() || Findings.wanted(registry)) {
			findings.section("registries").put(registry.toString(), ids);
		}
	}

	/** A mod's tags with all they hold, and of the game's and Forge's tags what mods have put into them. */
	private void tag(ResourceLocation registry, ResourceLocation name, Stream<ResourceLocation> members) {
		boolean own = Findings.wanted(name);
		if (!own && !name.getNamespace().equals("minecraft") && !name.getNamespace().equals("forge")) {
			return;
		}
		List<String> listed = members.filter(member -> own || Findings.wanted(member)).map(ResourceLocation::toString).sorted().toList();
		if (own || !listed.isEmpty()) {
			findings.section("tags").put(registry + " #" + name, listed);
		}
	}

	private void loot(String name, LootDataType<?> type) {
		List<String> ids = server.getLootData().getKeys(type).stream().filter(Findings::wanted).map(ResourceLocation::toString)
				.sorted().toList();
		if (!ids.isEmpty()) {
			findings.section("registries").put(name, ids);
		}
	}
}
