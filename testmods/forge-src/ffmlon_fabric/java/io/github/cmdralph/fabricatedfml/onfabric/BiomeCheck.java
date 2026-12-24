package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.Carvers;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** What Fabric API's biome modifications change of a biome's maps is still so once Forge has applied its own modifiers. */
final class BiomeCheck {
	private static final String API = "net.fabricmc.fabric.api.biome.v1.";
	private static final String CONTEXT = API + "BiomeModificationContext";
	private static final double ENERGY = 0.75;
	private static final double CHARGE = 0.25;

	/** A biome of the mod's own, whose file names no kind of mob. */
	private static final ResourceKey<Biome> BARE = ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "bare"));

	private BiomeCheck() {
	}

	static void register() {
		change("costs_added", "ADDITIONS", Biomes.PLAINS, context -> FabricApi.call(CONTEXT + "$SpawnSettingsContext",
				FabricApi.call(CONTEXT, context, "getSpawnSettings"), "setSpawnCost", EntityType.PIG, CHARGE, ENERGY));
		change("costs_cleared", "REMOVALS", Biomes.WARPED_FOREST, context -> FabricApi.call(CONTEXT + "$SpawnSettingsContext",
				FabricApi.call(CONTEXT, context, "getSpawnSettings"), "clearSpawnCost", EntityType.ENDERMAN));
		change("spawn_added", "ADDITIONS", BARE, context -> FabricApi.call(CONTEXT + "$SpawnSettingsContext",
				FabricApi.call(CONTEXT, context, "getSpawnSettings"), "addSpawn", MobCategory.CREATURE,
				new MobSpawnSettings.SpawnerData(EntityType.PIG, 1, 1, 1)));
		change("carver_added", "ADDITIONS", Biomes.THE_END, context -> FabricApi.call(CONTEXT + "$GenerationSettingsContext",
				FabricApi.call(CONTEXT, context, "getGenerationSettings"), "addCarver", GenerationStep.Carving.AIR, Carvers.CAVE));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class,
				event -> OnFabric.report("biomes", problem(event.getServer().registryAccess().registryOrThrow(Registries.BIOME))));
	}

	private static void change(String name, String phase, ResourceKey<Biome> biome, Consumer<Object> change) {
		Predicate<Object> selects = context -> FabricApi.call(API + "BiomeSelectionContext", context, "getBiomeKey") == biome;
		Object modification = FabricApi.call(API + "BiomeModifications", null, "create", ResourceLocation.fromNamespaceAndPath(OnFabric.ID, name));
		FabricApi.call(API + "BiomeModification", modification, "add", FabricApi.constant(API + "ModificationPhase", phase), selects, change);
	}

	private static @Nullable String problem(Registry<Biome> biomes) {
		MobSpawnSettings.MobSpawnCost added = biomes.getOrThrow(Biomes.PLAINS).getMobSettings().getMobSpawnCost(EntityType.PIG);
		if (added == null || added.charge() != CHARGE || added.energyBudget() != ENERGY) return "a cost added to the plains is " + added;
		MobSpawnSettings.MobSpawnCost cleared = biomes.getOrThrow(Biomes.WARPED_FOREST).getMobSettings().getMobSpawnCost(EntityType.ENDERMAN);
		if (cleared != null) return "a cost cleared from the warped forest is " + cleared;
		if (biomes.getOrThrow(BARE).getMobSettings().getMobs(MobCategory.CREATURE).isEmpty()) return "a mob added to a biome without any is gone";
		boolean carved = biomes.getOrThrow(Biomes.THE_END).getGenerationSettings().getCarvers(GenerationStep.Carving.AIR).iterator().hasNext();
		return carved ? null : "a carver added to the End is gone";
	}
}
