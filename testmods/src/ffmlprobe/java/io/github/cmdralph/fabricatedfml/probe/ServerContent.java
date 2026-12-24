package io.github.cmdralph.fabricatedfml.probe;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.registries.DataMapLoader;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import org.jspecify.annotations.Nullable;

/** What the mods have added to a server: nothing here changes the world. */
final class ServerContent {
	private final MinecraftServer server;
	private final Findings findings;

	ServerContent(MinecraftServer server, Findings findings) {
		this.server = server;
		this.findings = findings;
	}

	void list(@Nullable CommandDispatcher<CommandSourceStack> commands) {
		findings.guard("registries", this::registries);
		findings.guard("recipes", this::recipes);
		findings.guard("advancements", this::advancements);
		findings.guard("attributes", this::attributes);
		findings.guard("creative tabs", this::creativeTabs);
		findings.guard("commands", () -> commands(commands));
		findings.guard("data maps", this::dataMaps);
		findings.guard("configs", this::configs);
	}

	/** Built-in registries, those of data packs, and those a reload fills, such as the loot tables. */
	private void registries() {
		Map<Identifier, HolderLookup.RegistryLookup<?>> lookups = new TreeMap<>();
		Stream.concat(server.registryAccess().listRegistries(), server.reloadableRegistries().lookup().listRegistries())
				.forEach(lookup -> lookups.putIfAbsent(lookup.key().identifier(), lookup));
		lookups.forEach((id, lookup) -> findings.guard("registry " + id, () -> registry(id, lookup)));
	}

	/** A mod's tags with all they hold but Fabric API's additions, and of the game's tags what mods have put into them. */
	private <T> void registry(Identifier id, HolderLookup.RegistryLookup<T> lookup) {
		List<String> ids = lookup.listElementIds().map(ResourceKey::identifier).filter(Findings::wanted)
				.map(Identifier::toString).sorted().toList();
		if (!ids.isEmpty() || Findings.wanted(id)) {
			findings.section("registries").put(id.toString(), ids);
		}
		FabricTags fabric = FabricTags.of(server.getResourceManager(), lookup);
		lookup.listTags().forEach(tag -> {
			Identifier name = tag.key().location();
			boolean own = Findings.wanted(name);
			if (!own && !name.getNamespace().equals("minecraft")) {
				return;
			}
			Set<Identifier> added = fabric.addedTo(name);
			List<String> members = tag.stream().flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::identifier)
					.filter(member -> (own || Findings.wanted(member)) && !added.contains(member)).map(Identifier::toString).sorted().toList();
			if (own || !members.isEmpty()) {
				findings.section("tags").put(id + " #" + name, members);
			}
		});
	}

	private void recipes() {
		Map<String, List<String>> byType = new TreeMap<>();
		for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
			Identifier id = holder.id().identifier();
			if (Findings.wanted(id)) {
				String type = String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType()));
				byType.computeIfAbsent(type, key -> new ArrayList<>()).add(id.toString());
			}
		}
		byType.values().forEach(Collections::sort);
		findings.section("recipes").putAll(byType);
	}

	private void advancements() {
		findings.list("advancements", server.getAdvancements().getAllAdvancements().stream().map(holder -> holder.id())
				.filter(Findings::wanted).map(Identifier::toString).collect(Collectors.toList()));
	}

	/** Of a mod's entities all attributes; of the game's those that are a mod's. */
	private void attributes() {
		for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
			if (!DefaultAttributes.hasSupplier(type)) {
				continue;
			}
			Identifier entity = BuiltInRegistries.ENTITY_TYPE.getKey(type);
			findings.guard("attributes of " + entity, () -> {
				@SuppressWarnings("unchecked")
				AttributeSupplier supplier = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type);
				Map<String, String> values = new TreeMap<>();
				BuiltInRegistries.ATTRIBUTE.listElements().forEach(attribute -> {
					Identifier id = attribute.key().identifier();
					if ((Findings.wanted(entity) || Findings.wanted(id)) && supplier.hasAttribute(attribute)) {
						values.put(id.toString(), String.valueOf(supplier.getBaseValue(attribute)));
					}
				});
				findings.put("attributes", entity.toString(), values);
			});
		}
	}

	/** A mod's tabs with all they show, and of the game's tabs what mods have put into them. */
	private void creativeTabs() {
		DynamicOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
		CreativeModeTabs.tryRebuildTabContents(server.getWorldData().enabledFeatures(), true, server.registryAccess());
		for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
			// The others are the search, the hotbar and the inventory.
			if (tab.getType() != CreativeModeTab.Type.CATEGORY) {
				continue;
			}
			Identifier id = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab);
			Map<String, Integer> counts = new TreeMap<>();
			for (ItemStack stack : tab.getDisplayItems()) {
				Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
				if (Findings.wanted(id) || Findings.wanted(item)) {
					counts.merge(item + components(stack, ops), 1, Integer::sum);
				}
			}
			if (Findings.wanted(id) || !counts.isEmpty()) {
				findings.section("creative_tabs").put(id.toString(), counts);
			}
		}
	}

	/** What tells a stack from others of its item. Lists are sorted: some mods keep them in a map that has another order in each run. */
	private String components(ItemStack stack, DynamicOps<JsonElement> ops) {
		if (!FfmlProbe.LISTS_ONLY || stack.getComponentsPatch().isEmpty()) {
			return "";
		}
		String[] text = new String[1];
		String error = findings.attempt(() -> text[0] = canonical(DataComponentPatch.CODEC.encodeStart(ops, stack.getComponentsPatch()).getOrThrow(), true));
		return " " + (error != null ? error : findings.plain(text[0]));
	}

	/** The names a command can start with. */
	private void commands(@Nullable CommandDispatcher<CommandSourceStack> commands) {
		if (commands == null) {
			throw new IllegalStateException("RegisterCommandsEvent never came");
		}
		findings.list("commands", commands.getRoot().getChildren().stream().map(CommandNode::getName).collect(Collectors.toList()));
	}

	private void dataMaps() {
		RegistryManager.getDataMaps().forEach((registry, types) -> types.values().forEach(
				type -> findings.guard("data map " + type.id(), () -> dataMap(type))));
	}

	/** Of a mod's data map all entries but those through Fabric API's additions to tags; of another's those of a mod's things. */
	private <R, T> void dataMap(DataMapType<R, T> type) throws IOException {
		Registry<R> registry = server.registryAccess().lookupOrThrow(type.registryKey());
		DynamicOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
		boolean own = Findings.wanted(type.id());
		Set<Identifier> added = FabricTags.of(server.getResourceManager(), registry).addedThrough(keys(type));
		Map<String, String> values = new TreeMap<>();
		registry.getDataMap(type).forEach((key, value) -> {
			if (!own && !Findings.wanted(key.identifier()) || added.contains(key.identifier())) {
				return;
			}
			String[] text = new String[1];
			String error = findings.attempt(() -> text[0] = canonical(type.codec().encodeStart(ops, value).getOrThrow(), false));
			values.put(key.identifier().toString(), error != null ? error : findings.clean(text[0]));
		});
		findings.put("data_maps", type.registryKey().identifier() + " " + type.id(), values);
	}

	/** What a data map's files name: things, and tags with a # before them. */
	private Set<String> keys(DataMapType<?, ?> type) throws IOException {
		String folder = DataMapLoader.PATH + "/" + DataMapLoader.getFolderLocation(type.registryKey().identifier());
		Set<String> keys = new HashSet<>();
		for (Resource resource : server.getResourceManager().getResourceStack(type.id().withPath(path -> folder + "/" + path + ".json"))) {
			try (Reader reader = resource.openAsReader()) {
				JsonObject values = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("values");
				if (values != null) {
					keys.addAll(values.keySet());
				}
			}
		}
		return keys;
	}

	/** JSON with the names of each object in order: some codecs write them as a hash map has them. */
	private static String canonical(JsonElement json, boolean sorted) {
		if (json.isJsonObject()) {
			return new TreeMap<>(json.getAsJsonObject().asMap()).entrySet().stream()
					.map(entry -> entry.getKey() + ":" + canonical(entry.getValue(), sorted)).collect(Collectors.joining(",", "{", "}"));
		}
		if (json.isJsonArray()) {
			Stream<String> parts = json.getAsJsonArray().asList().stream().map(part -> canonical(part, sorted));
			return (sorted ? parts.sorted() : parts).collect(Collectors.joining(",", "[", "]"));
		}
		return json.toString();
	}

	/** Those a server has loaded with their values; the client's are only named. */
	private void configs() {
		for (ModConfig config : new TreeMap<>(ModConfigs.getFileMap()).values()) {
			if (!Findings.wanted(config.getModId())) {
				continue;
			}
			findings.guard("config " + config.getFileName(), () -> {
				Map<String, String> values = new TreeMap<>();
				if (config.getSpec() instanceof ModConfigSpec spec && spec.isLoaded()) {
					values(values, "", spec.getValues());
				}
				findings.section("configs").put(config.getFileName(), values);
			});
		}
	}

	private void values(Map<String, String> into, String path, UnmodifiableConfig config) {
		for (UnmodifiableConfig.Entry entry : config.entrySet()) {
			String name = path + entry.getKey();
			Object value = entry.getRawValue();
			if (value instanceof ModConfigSpec.ConfigValue<?> set) {
				String[] text = new String[1];
				String error = findings.attempt(() -> text[0] = String.valueOf(set.get()));
				// In full: a list may come in another order at each launch, and what is cut off can't be put in order.
				into.put(name, error != null ? error : findings.plain(text[0]));
			} else if (value instanceof UnmodifiableConfig nested) {
				values(into, name + ".", nested);
			}
		}
	}
}
