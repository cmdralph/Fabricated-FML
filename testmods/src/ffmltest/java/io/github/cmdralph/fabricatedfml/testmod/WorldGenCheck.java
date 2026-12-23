package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.common.world.ModifiableBiomeInfo;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

/** Data files that change a biome and a structure: with a modifier of the mod's own, with NeoForge's, and with its sets. */
final class WorldGenCheck {
	private static final DeferredRegister<MapCodec<? extends BiomeModifier>> MODIFIERS =
			DeferredRegister.create(NeoForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS, FfmlTest.ID);

	private WorldGenCheck() {
	}

	/** Lets it rain in some biomes. */
	private record Wet(HolderSet<Biome> biomes) implements BiomeModifier {
		private static final MapCodec<Wet> CODEC = Biome.LIST_CODEC.fieldOf("biomes").xmap(Wet::new, Wet::biomes);

		/** Up to Minecraft 26.2. */
		public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
			if (phase == Phase.MODIFY && biomes.contains(biome)) {
				builder.getClimateSettings().setHasPrecipitation(true);
			}
		}

		/** Since Minecraft 26.3. */
		public void modify(RegistryAccess registries, Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
			modify(biome, phase, builder);
		}

		@Override
		public MapCodec<? extends BiomeModifier> codec() {
			return CODEC;
		}
	}

	static void register(IEventBus modBus) {
		MODIFIERS.register("wet", () -> Wet.CODEC);
		MODIFIERS.register(modBus);
	}

	static void check(ServerLevel level) {
		Checks.run("worldgen", level, () -> problem(level));
	}

	private static @Nullable String problem(ServerLevel level) {
		var biomes = level.registryAccess().lookupOrThrow(Registries.BIOME);
		Biome changed = biomes.getOrThrow(Biomes.THE_VOID).value();
		Biome other = biomes.getOrThrow(Biomes.DESERT).value();
		if (!changed.hasPrecipitation() || other.hasPrecipitation()) {
			return "it rains in the void: " + changed.hasPrecipitation() + ", and in the desert: " + other.hasPrecipitation();
		}
		var ore = level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE)
				.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Identifier.withDefaultNamespace("ore_dirt")));
		if (changed.getGenerationSettings().features().stream().noneMatch(step -> step.contains(ore))) {
			return "the void has no dirt: " + changed.getGenerationSettings().features();
		}
		var structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		Structure hut = structures.getOrThrow(BuiltinStructures.SWAMP_HUT).value();
		if (hut.spawnOverrides().containsKey(MobCategory.MONSTER) || !hut.spawnOverrides().containsKey(MobCategory.CREATURE)) {
			return "a swamp hut still has spawns of its own for " + hut.spawnOverrides().keySet();
		}
		return structures.getOrThrow(BuiltinStructures.OCEAN_MONUMENT).value().spawnOverrides().isEmpty() ? "an ocean monument lost its spawns" : null;
	}
}
