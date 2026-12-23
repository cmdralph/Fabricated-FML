package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.List;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;

/**
 * What a mod asks of the platform with JSON files alone, without a class. The folders and texts are those of NeoForge 26.1
 * to 26.4: DataMapLoader.PATH, LootModifierManager's folder and the two modifier registries, whose namespace Registries puts
 * before their path, ConditionalOps.DEFAULT_CONDITIONS_KEY, the holder set types of NeoForgeMod, and the keys that
 * IngredientCodecs, UnbakedModelParser, NeoForgeModelProperties, ExtraFaceData and BlockStateModelHooks read. The last four
 * are read by the game's own classes, as NeoForge changes them, and by no class of the API.
 */
enum DataFiles {
	DATA_MAPS("data_maps", "data/data_maps", "registries/datamaps/DataMapType"),
	LOOT_MODIFIERS("loot_modifiers", "data/loot_modifiers", "common/loot/LootModifierManager"),
	BIOME_MODIFIERS("biome_modifier", "data/neoforge/biome_modifier", "common/world/BiomeModifier", "common/world/ModifiableBiomeInfo"),
	STRUCTURE_MODIFIERS("structure_modifier", "data/neoforge/structure_modifier", "common/world/StructureModifier",
			"common/world/ModifiableStructureInfo"),
	CONDITIONS("conditions", "data#neoforge:conditions", "common/conditions/ICondition"),
	INGREDIENTS("ingredients", "data#neoforge:ingredient_type", "common/crafting/IngredientCodecs"),
	HOLDER_SETS("holder_sets", "data#neoforge:any|neoforge:and|neoforge:or|neoforge:not", "registries/holdersets/ICustomHolderSet"),
	MODELS("models", "assets/models#loader|transform|visibility|neoforge_data", "client/model/UnbakedModelParser",
			"client/model/NeoForgeModelProperties", "client/model/ExtraFaceData"),
	BLOCK_STATES("block_states", "assets/blockstates#type|neoforge:definition_type", "client/model/block/BlockStateModelHooks",
			"client/model/block/CustomUnbakedBlockStateModel"),
	TAG_REMOVALS("tag_removals", "data/tags#remove", List.of("tags/TagFile#<clinit>")),
	SEED_OVERRIDES("seed_overrides", "data/dimension#neoforge:seed_override",
			List.of("world/level/dimension/LevelStem#<clinit>", "server/level/ServerLevel#<init>")),
	INSERTED_TEXT("inserted_text", "assets/lang#neoforge:inserting|index", List.of("network/chat/ComponentSerialization#bootstrap")),
	PACK_OVERLAYS("pack_overlays", "pack.mcmeta#neoforge:overlays", List.of("server/packs/repository/Pack#readPackMetadata"));

	private final String id;
	private final String trigger;
	private final List<String> readers;
	private final List<String> methods;

	DataFiles(String id, String trigger, String... readers) {
		this(id, trigger, List.of(readers), List.of());
	}

	DataFiles(String id, String trigger, List<String> methods) {
		this(id, trigger, List.of(), methods);
	}

	DataFiles(String id, String trigger, List<String> readers, List<String> methods) {
		this.id = id;
		this.trigger = trigger;
		this.readers = readers.stream().map(reader -> "net/neoforged/neoforge/" + reader).toList();
		this.methods = methods.stream().map(method -> "net/minecraft/" + method).toList();
	}

	/** Finds in a jar what any of these is. */
	static FileTriggers search() {
		return new FileTriggers(Stream.of(values()).map(files -> FileTriggers.PREFIX + files.trigger).toList());
	}

	/** What a seam's trigger names them by, without {@link FileTriggers#PREFIX}. */
	String trigger() {
		return trigger;
	}

	/** The API classes that read them: they belong to the seam of the first one's feature. */
	List<String> readers() {
		return readers;
	}

	/** Whether a method of the game reads them, or what comes of them, once it is NeoForge's. */
	boolean isReadIn(String owner, String method) {
		return methods.contains(owner + "#" + method);
	}

	/** The row for them where no hook of that feature exists. */
	String row() {
		return "data:" + id;
	}
}
