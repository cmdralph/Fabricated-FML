package io.github.cmdralph.fabricatedfml.probe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.registries.ForgeRegistries;

/** What a client lacks to draw what the mods have added. */
final class ClientModels {
	private final Minecraft minecraft;
	private final Findings findings;

	ClientModels(Minecraft minecraft, Findings findings) {
		this.minecraft = minecraft;
		this.findings = findings;
	}

	void list() {
		findings.guard("block models", this::blockModels);
		findings.guard("item models", this::itemModels);
		findings.guard("textures", this::textures);
	}

	/** A state without a model has the missing one; a model that is not there leaves it the missing particle. */
	private void blockModels() {
		var models = minecraft.getModelManager().getBlockModelShaper();
		missing("missing_block_models", ClientContent.mods(ForgeRegistries.BLOCKS), id -> ForgeRegistries.BLOCKS.getValue(id)
				.getStateDefinition().getPossibleStates().stream()
				.anyMatch(state -> lacks(models.getBlockModel(state))));
	}

	private void itemModels() {
		var models = minecraft.getItemRenderer().getItemModelShaper();
		missing("missing_item_models", ClientContent.mods(ForgeRegistries.ITEMS), id -> {
			BakedModel model = models.getItemModel(new ItemStack(ForgeRegistries.ITEMS.getValue(id)));
			return lacks(model);
		});
	}

	/** The missing model itself, or a model that drew its particle from it: each missing model is baked anew. */
	private boolean lacks(BakedModel model) {
		return model == minecraft.getModelManager().getMissingModel() || missing(model.getParticleIcon(ModelData.EMPTY));
	}

	private static boolean missing(TextureAtlasSprite sprite) {
		return sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation());
	}

	/** Each is asked about by itself: a mod's model can throw, which must not cost the answers about the others. */
	private void missing(String section, List<ResourceLocation> ids, Predicate<ResourceLocation> missing) {
		List<String> found = new ArrayList<>();
		for (ResourceLocation id : ids) {
			findings.guard(section + " " + id, () -> {
				if (missing.test(id)) {
					found.add(id.toString());
				}
			});
		}
		findings.list(section, found);
	}

	/** Each texture that a mod's model names and that the atlas of blocks and items does not have. */
	private void textures() {
		TextureAtlas atlas = minecraft.getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS);
		Set<String> missing = new TreeSet<>();
		Map<ResourceLocation, Resource> models = new TreeMap<>(minecraft.getResourceManager().listResources("models",
				id -> Findings.wanted(id) && id.getPath().endsWith(".json")));
		models.forEach((file, resource) -> findings.guard("model " + file, () -> {
			for (ResourceLocation texture : named(resource)) {
				if (!atlas.getSprite(texture).contents().name().equals(texture)) {
					missing.add(texture.toString());
				}
			}
		}));
		findings.list("missing_textures", missing.stream().toList());
	}

	/** The textures a model names, not those it takes from its parent by a "#name". */
	private static List<ResourceLocation> named(Resource resource) throws IOException {
		try (Reader reader = resource.openAsReader()) {
			JsonElement model = JsonParser.parseReader(reader);
			JsonObject textures = model.getAsJsonObject().getAsJsonObject("textures");
			if (textures == null) {
				return List.of();
			}
			return textures.asMap().values().stream().map(JsonElement::getAsString).filter(name -> !name.startsWith("#"))
					.map(ResourceLocation::tryParse).filter(Objects::nonNull).toList();
		}
	}
}
