package io.github.cmdralph.fabricatedfml.probe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.item.MissingItemModel;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/** What the mods have added to a client, and what it lacks to draw it. */
final class ClientContent {
	private final Minecraft minecraft;
	private final Findings findings;

	ClientContent(Minecraft minecraft, Findings findings) {
		this.minecraft = minecraft;
		this.findings = findings;
	}

	void list() {
		findings.guard("key mappings", this::keyMappings);
		findings.guard("menu screens", this::menuScreens);
		findings.guard("entity renderers", this::entityRenderers);
		findings.guard("block entity renderers", this::blockEntityRenderers);
		findings.guard("particle providers", this::particleProviders);
		findings.guard("block models", this::blockModels);
		findings.guard("item models", this::itemModels);
		findings.guard("textures", this::textures);
	}

	/** All of them: the game's are the same everywhere, and a mod's need not be named after it. */
	private void keyMappings() {
		for (KeyMapping mapping : minecraft.options.keyMappings) {
			findings.section("key_mappings").put(mapping.getName(), mapping.getCategory().id().toString());
		}
	}

	private static <T> List<Identifier> mods(Registry<T> registry) {
		return registry.keySet().stream().filter(Findings::wanted).sorted().toList();
	}

	private void menuScreens() {
		findings.list("menu_screens", mods(BuiltInRegistries.MENU).stream()
				.filter(id -> MenuScreens.getConstructor(BuiltInRegistries.MENU.getValue(id)) != null).map(Identifier::toString)
				.collect(Collectors.toList()));
	}

	private void entityRenderers() {
		for (Identifier id : mods(BuiltInRegistries.ENTITY_TYPE)) {
			Object renderer = minecraft.getEntityRenderDispatcher().renderers.get(BuiltInRegistries.ENTITY_TYPE.getValue(id));
			if (renderer != null) {
				findings.section("entity_renderers").put(id.toString(), findings.clean(renderer.getClass().getName()));
			}
		}
	}

	private void blockEntityRenderers() {
		for (Identifier id : mods(BuiltInRegistries.BLOCK_ENTITY_TYPE)) {
			Object renderer = minecraft.getBlockEntityRenderDispatcher().renderers
					.get(BuiltInRegistries.BLOCK_ENTITY_TYPE.getValue(id));
			if (renderer != null) {
				findings.section("block_entity_renderers").put(id.toString(), findings.clean(renderer.getClass().getName()));
			}
		}
	}

	/** NeoForge keeps the providers by the particle's id, the game by its number. */
	private void particleProviders() throws ReflectiveOperationException {
		Object providers = ParticleResources.class.getMethod("getProviders").invoke(minecraft.particleEngine.resourceManager);
		Set<Object> keys = new HashSet<>(((Map<?, ?>) providers).keySet());
		findings.list("particle_providers", mods(BuiltInRegistries.PARTICLE_TYPE).stream().filter(id -> {
			ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
			return keys.contains(id) || keys.contains(BuiltInRegistries.PARTICLE_TYPE.getId(type));
		}).map(Identifier::toString).collect(Collectors.toList()));
	}

	/** A state without a model has the missing one; a model that is not there leaves it the missing particle. */
	private void blockModels() {
		BlockStateModelSet models = minecraft.getModelManager().getBlockStateModelSet();
		findings.list("missing_block_models", mods(BuiltInRegistries.BLOCK).stream().filter(id -> {
			Block block = BuiltInRegistries.BLOCK.getValue(id);
			return block.getStateDefinition().getPossibleStates().stream().anyMatch(state -> models.get(state) == models.missingModel()
					|| models.getParticleMaterial(state).sprite().contents().name().equals(MissingTextureAtlasSprite.getLocation()));
		}).map(Identifier::toString).collect(Collectors.toList()));
	}

	private void itemModels() {
		findings.list("missing_item_models", mods(BuiltInRegistries.ITEM).stream().filter(id -> {
			Identifier model = new ItemStack(BuiltInRegistries.ITEM.getValue(id)).get(DataComponents.ITEM_MODEL);
			return model != null && minecraft.getModelManager().getItemModel(model) instanceof MissingItemModel;
		}).map(Identifier::toString).collect(Collectors.toList()));
	}

	/** Each texture that a mod's model names and that neither the blocks' nor the items' atlas has. */
	private void textures() {
		List<TextureAtlas> atlases = List.of(minecraft.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS),
				minecraft.getAtlasManager().getAtlasOrThrow(AtlasIds.ITEMS));
		Set<String> missing = new TreeSet<>();
		Map<Identifier, Resource> models = new TreeMap<>(minecraft.getResourceManager().listResources("models",
				id -> Findings.wanted(id) && id.getPath().endsWith(".json")));
		models.forEach((file, resource) -> findings.guard("model " + file, () -> {
			for (Identifier texture : named(resource)) {
				if (atlases.stream().noneMatch(atlas -> atlas.getSprite(texture).contents().name().equals(texture))) {
					missing.add(texture.toString());
				}
			}
		}));
		findings.list("missing_textures", missing.stream().toList());
	}

	/** The textures a model names, not those it takes from its parent by a "#name". */
	private static List<Identifier> named(Resource resource) throws IOException {
		try (Reader reader = resource.openAsReader()) {
			JsonElement model = JsonParser.parseReader(reader);
			JsonObject textures = model.getAsJsonObject().getAsJsonObject("textures");
			if (textures == null) {
				return List.of();
			}
			return textures.asMap().values().stream()
					.map(value -> value.isJsonObject() ? value.getAsJsonObject().get("sprite") : value)
					.map(JsonElement::getAsString).filter(name -> !name.startsWith("#")).map(Identifier::parse).toList();
		}
	}
}
