package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.common.world.ModifiableBiomeInfo;
import net.minecraftforge.common.world.ModifiableStructureInfo;
import net.minecraftforge.common.world.StructureModifier;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/** What data files of the mod change in biomes and structures, with Forge's modifiers and ones of the mod's own. */
final class WorldGenCheck {
	private static final DeferredRegister<Codec<? extends BiomeModifier>> BIOME_MODIFIERS =
			DeferredRegister.create(ForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS, FfmlTest.ID);
	private static final DeferredRegister<Codec<? extends StructureModifier>> STRUCTURE_MODIFIERS =
			DeferredRegister.create(ForgeRegistries.Keys.STRUCTURE_MODIFIER_SERIALIZERS, FfmlTest.ID);

	private WorldGenCheck() {
	}

	/** Lets it rain in some biomes. */
	private record Wet(HolderSet<Biome> biomes) implements BiomeModifier {
		static final Codec<Wet> CODEC = Biome.LIST_CODEC.fieldOf("biomes").xmap(Wet::new, Wet::biomes).codec();

		@Override
		public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
			if (phase == Phase.MODIFY && biomes.contains(biome)) {
				builder.getClimateSettings().setHasPrecipitation(true);
			}
		}

		@Override
		public Codec<? extends BiomeModifier> codec() {
			return CODEC;
		}
	}

	/** Takes a structure's own monster spawns away. */
	private record Calm(HolderSet<Structure> structures) implements StructureModifier {
		static final Codec<Calm> CODEC =
				RegistryCodecs.homogeneousList(Registries.STRUCTURE).fieldOf("structures").xmap(Calm::new, Calm::structures).codec();

		@Override
		public void modify(Holder<Structure> structure, Phase phase, ModifiableStructureInfo.StructureInfo.Builder builder) {
			if (phase == Phase.MODIFY && structures.contains(structure)) {
				builder.getStructureSettings().removeSpawnOverrides(MobCategory.MONSTER);
			}
		}

		@Override
		public Codec<? extends StructureModifier> codec() {
			return CODEC;
		}
	}

	static void register(IEventBus modBus) {
		BIOME_MODIFIERS.register("wet", () -> Wet.CODEC);
		STRUCTURE_MODIFIERS.register("calm", () -> Calm.CODEC);
		BIOME_MODIFIERS.register(modBus);
		STRUCTURE_MODIFIERS.register(modBus);
	}

	static void check(ServerLevel level) {
		Checks.run("worldgen", level, () -> problem(level));
	}

	private static @Nullable String problem(ServerLevel level) {
		var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
		Biome changed = biomes.getOrThrow(Biomes.THE_VOID);
		Biome other = biomes.getOrThrow(Biomes.DESERT);
		if (!changed.hasPrecipitation() || other.hasPrecipitation()) {
			return "it rains in the void: " + changed.hasPrecipitation() + ", and in the desert: " + other.hasPrecipitation();
		}
		var ore = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).getHolderOrThrow(
				ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath("minecraft", "ore_dirt")));
		if (changed.getGenerationSettings().features().stream().noneMatch(step -> step.contains(ore))) {
			return "the void has no dirt: " + changed.getGenerationSettings().features();
		}
		var creatures = changed.getMobSettings().getMobs(MobCategory.CREATURE).unwrap();
		if (creatures.stream().noneMatch(spawn -> spawn.type == EntityType.PIG)) {
			return "no pig spawns in the void: " + creatures;
		}
		var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
		Structure hut = structures.getOrThrow(BuiltinStructures.SWAMP_HUT);
		if (hut.spawnOverrides().containsKey(MobCategory.MONSTER) || !hut.spawnOverrides().containsKey(MobCategory.CREATURE)) {
			return "a swamp hut still has spawns of its own for " + hut.spawnOverrides().keySet();
		}
		return structures.getOrThrow(BuiltinStructures.OCEAN_MONUMENT).spawnOverrides().isEmpty()
				? "an ocean monument lost its spawns" : null;
	}
}
