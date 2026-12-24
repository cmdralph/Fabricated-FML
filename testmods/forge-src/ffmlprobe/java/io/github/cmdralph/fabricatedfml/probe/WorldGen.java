package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.minecraftforge.common.world.ModifiableBiomeInfo;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * What biomes and structures hold once Forge's modifiers are through. A mod's are written in full; of the others what the
 * modifiers added, with a plus, and took away, with a minus.
 */
final class WorldGen {
	private final MinecraftServer server;
	private final Findings findings;

	WorldGen(MinecraftServer server, Findings findings) {
		this.server = server;
		this.findings = findings;
	}

	void biomes() {
		Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
		biomes.holders().forEach(holder -> {
			ResourceLocation id = holder.key().location();
			findings.guard("biome " + id, () -> {
				ModifiableBiomeInfo info = holder.value().modifiableBiomeInfo();
				record("biomes", id, lines(info.getOriginalBiomeInfo()), lines(info.get()));
			});
		});
	}

	void structures() {
		Registry<Structure> structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
		structures.holders().forEach(holder -> {
			ResourceLocation id = holder.key().location();
			findings.guard("structure " + id, () -> {
				var info = holder.value().modifiableStructureInfo();
				record("structures", id, lines(info.getOriginalStructureInfo().structureSettings()),
						lines(info.get().structureSettings()));
			});
		});
	}

	private void record(String section, ResourceLocation id, Set<String> before, Set<String> now) {
		List<String> lines = new ArrayList<>();
		if (Findings.wanted(id)) {
			lines.addAll(now);
		} else {
			now.stream().filter(line -> !before.contains(line)).forEach(line -> lines.add("+ " + line));
			before.stream().filter(line -> !now.contains(line)).forEach(line -> lines.add("- " + line));
		}
		if (!lines.isEmpty()) {
			findings.section(section).put(id.toString(), lines);
		}
	}

	private Set<String> lines(ModifiableBiomeInfo.BiomeInfo info) {
		Set<String> lines = new TreeSet<>();
		var climate = info.climateSettings();
		lines.add("climate " + climate.hasPrecipitation() + " " + climate.temperature() + " " + climate.downfall() + " "
				+ climate.temperatureModifier().name());
		BiomeSpecialEffects effects = info.effects();
		lines.add("effects " + effects.getSkyColor() + " " + effects.getFogColor() + " " + effects.getWaterColor() + " "
				+ effects.getWaterFogColor() + " " + effects.getGrassColorOverride() + " " + effects.getFoliageColorOverride());
		var features = info.generationSettings().features();
		for (int step = 0; step < features.size(); step++) {
			String stepName = GenerationStep.Decoration.values()[step].name().toLowerCase(Locale.ROOT);
			for (Holder<?> feature : features.get(step)) {
				lines.add("feature " + stepName + " " + name(feature));
			}
		}
		for (GenerationStep.Carving step : GenerationStep.Carving.values()) {
			for (Holder<?> carver : info.generationSettings().getCarvers(step)) {
				lines.add("carver " + step.name().toLowerCase(Locale.ROOT) + " " + name(carver));
			}
		}
		for (MobCategory category : MobCategory.values()) {
			spawns(lines, category, info.mobSpawnSettings().getMobs(category));
		}
		return lines;
	}

	private Set<String> lines(Structure.StructureSettings settings) {
		Set<String> lines = new TreeSet<>();
		lines.add("step " + settings.step().name() + " " + settings.terrainAdaptation().name());
		for (Holder<Biome> biome : settings.biomes()) {
			lines.add("biome " + name(biome));
		}
		settings.spawnOverrides().forEach((category, override) -> {
			StructureSpawnOverride.BoundingBoxType box = override.boundingBox();
			lines.add("override " + category.getName() + " " + box.name());
			spawns(lines, category, override.spawns());
		});
		return lines;
	}

	private static void spawns(Set<String> lines, MobCategory category, WeightedRandomList<MobSpawnSettings.SpawnerData> spawns) {
		for (MobSpawnSettings.SpawnerData spawn : spawns.unwrap()) {
			lines.add("spawn " + category.getName() + " " + ForgeRegistries.ENTITY_TYPES.getKey(spawn.type) + " "
					+ spawn.getWeight().asInt() + " " + spawn.minCount + "-" + spawn.maxCount);
		}
	}

	/** The id of what a data file gives, or nothing to name one made in code by. */
	private static String name(Holder<?> holder) {
		return holder.unwrapKey().map(key -> key.location().toString()).orElse("<made in code>");
	}
}
