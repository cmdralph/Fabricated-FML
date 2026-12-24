package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * What a mod asks of the platform with JSON files alone, without a class.
 *
 * <p>NeoForge's folders and texts are those of 26.1 to 26.4: DataMapLoader.PATH, LootModifierManager's folder and the two
 * modifier registries, whose namespace Registries puts before their path, ConditionalOps.DEFAULT_CONDITIONS_KEY, the holder
 * set types of NeoForgeMod, and the keys that IngredientCodecs, UnbakedModelParser, NeoForgeModelProperties, ExtraFaceData
 * and BlockStateModelHooks read; the files of RecipePriorityManager, CreativeModeTabRegistry and AnimationLoader, and the
 * sprite sources and conditions of an atlas. An enchantment names the platform's attributes by their ids. The last four are
 * read by the game's own classes, as NeoForge changes them, and by no class of the API.
 *
 * <p>Forge's are those of 47.4: LootModifierManager's folder, its two modifier registries, ICondition's key and that of
 * ConditionalRecipe and ConditionalAdvancement, the ingredient types that ForgeMod registers with CraftingHelper, its holder
 * sets, the keys that ExtendedBlockModelDeserializer and ForgeFaceData read, CreativeModeTabRegistry's file, the attributes
 * and their old ids, and the entries that the patched TagFile takes out of a tag.
 *
 * @param id      names the row of them where no hook of their feature exists
 * @param trigger what a seam's trigger names them by, without {@link io.github.cmdralph.fabricatedfml.core.translate.FileTriggers#PREFIX}
 * @param readers the API classes that read them: they belong to the seam of the first one's feature
 * @param loaders the classes that load them: the hooks that read what one of these writes serve the files
 * @param methods the game's methods that read them, or what comes of them, once the game is the platform's
 */
record DataFiles(String id, String trigger, List<String> readers, List<String> loaders, List<String> methods) {
	static final List<DataFiles> NEOFORGE = List.of(
			read("data_maps", "data/data_maps", "registries/datamaps/DataMapType"),
			read("loot_modifiers", "data/loot_modifiers", "common/loot/LootModifierManager"),
			read("biome_modifier", "data/neoforge/biome_modifier", "common/world/BiomeModifier", "common/world/ModifiableBiomeInfo"),
			read("structure_modifier", "data/neoforge/structure_modifier", "common/world/StructureModifier",
					"common/world/ModifiableStructureInfo"),
			// Only what their loaders write tells of these three: naming a loader says nothing, so it is no reader.
			loaded("recipe_priorities", "data/recipe_priorities.json", "common/crafting/RecipePriorityManager"),
			loaded("creative_tab_order", "data/creative_mode_tab_ordering.json", "common/CreativeModeTabRegistry"),
			loaded("entity_animations", "assets/neoforge/animations/entity", "client/entity/animation/json/AnimationLoader"),
			inGame("atlases", "assets/atlases#neoforge:conditions|neoforge:namespaced_directory|neoforge:directory_paletted_permutations",
					"client/renderer/texture/atlas/SpriteSources#<clinit>"),
			read("attributes", "data#neoforge:swim_speed|neoforge:nametag_distance|neoforge:creative_flight|neoforge:gliding_flight"),
			read("conditions", "data#neoforge:conditions", "common/conditions/ICondition"),
			read("ingredients", "data#neoforge:ingredient_type", "common/crafting/IngredientCodecs"),
			read("holder_sets", "data#neoforge:any|neoforge:and|neoforge:or|neoforge:not", "registries/holdersets/ICustomHolderSet"),
			read("models", "assets/models#loader|transform|visibility|neoforge_data", "client/model/UnbakedModelParser",
					"client/model/NeoForgeModelProperties", "client/model/ExtraFaceData"),
			read("block_states", "assets/blockstates#type|neoforge:definition_type", "client/model/block/BlockStateModelHooks",
					"client/model/block/CustomUnbakedBlockStateModel"),
			inGame("tag_removals", "data/tags#remove", "tags/TagFile#<clinit>"),
			inGame("seed_overrides", "data/dimension#neoforge:seed_override", "world/level/dimension/LevelStem#<clinit>",
					"server/level/ServerLevel#<init>"),
			inGame("inserted_text", "assets/lang#neoforge:inserting|index", "network/chat/ComponentSerialization#bootstrap"),
			inGame("pack_overlays", "pack.mcmeta#neoforge:overlays", "server/packs/repository/Pack#readPackMetadata"));

	static final List<DataFiles> FORGE = List.of(
			read("loot_modifiers", "data/loot_modifiers", "common/loot/LootModifierManager"),
			read("biome_modifier", "data/forge/biome_modifier", "common/world/BiomeModifier", "common/world/ModifiableBiomeInfo"),
			read("structure_modifier", "data/forge/structure_modifier", "common/world/StructureModifier",
					"common/world/ModifiableStructureInfo"),
			loaded("creative_tab_order", "data/creative_mode_tab_ordering.json", "common/CreativeModeTabRegistry"),
			read("attributes", "data#forge:swim_speed|forge:nametag_distance|forge:entity_gravity|forge:block_reach|forge:entity_reach"
					+ "|forge:step_height_addition|forge:reach_distance|forge:attack_range"),
			read("conditions", "data#forge:conditions", "common/crafting/conditions/ICondition"),
			// The key is one that vanilla's advancements have further in too, which costs a seam more than it must, never less.
			read("recipe_conditions", "data/recipes#conditions", "common/crafting/conditions/ICondition"),
			read("advancement_conditions", "data/advancements#conditions", "common/crafting/conditions/ICondition"),
			read("ingredients", "data#forge:compound|forge:nbt|forge:partial_nbt|forge:difference|forge:intersection",
					"common/crafting/CraftingHelper"),
			read("holder_sets", "data#forge:any|forge:and|forge:or|forge:not", "registries/holdersets/ICustomHolderSet"),
			read("models", "assets/models#loader|transform|visibility|forge_data", "client/model/ExtendedBlockModelDeserializer",
					"client/model/ForgeFaceData", "client/model/geometry/GeometryLoaderManager"),
			inGame("tag_removals", "data/tags#remove", "tags/TagFile#<clinit>"));

	/** Files whose readers load them too. */
	private static DataFiles read(String id, String trigger, String... readers) {
		return new DataFiles(id, trigger, List.of(readers), List.of(readers), List.of());
	}

	private static DataFiles loaded(String id, String trigger, String loader) {
		return new DataFiles(id, trigger, List.of(), List.of(loader), List.of());
	}

	private static DataFiles inGame(String id, String trigger, String... methods) {
		return new DataFiles(id, trigger, List.of(), List.of(), List.of(methods));
	}

	/**
	 * These with every class by its whole name.
	 *
	 * @param api  what the API's classes start with
	 * @param game a class of the game, by Mojang's name, as the game that runs calls it
	 */
	DataFiles in(String api, UnaryOperator<String> game) {
		return new DataFiles(id, trigger, readers.stream().map(api::concat).toList(), loaders.stream().map(api::concat).toList(),
				methods.stream().map(method -> {
					int split = method.indexOf('#');
					return game.apply("net/minecraft/" + method.substring(0, split)) + method.substring(split);
				}).toList());
	}

	/** Whether a method of the game reads them. */
	boolean isReadIn(String owner, String method) {
		return methods.contains(owner + "#" + method);
	}

	/** The row for them where no hook of that feature exists. */
	String row() {
		return "data:" + id;
	}
}
