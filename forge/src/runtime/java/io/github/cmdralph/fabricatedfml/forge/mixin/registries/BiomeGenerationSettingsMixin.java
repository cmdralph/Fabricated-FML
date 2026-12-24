package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** As {@link MobSpawnSettingsMixin}, for the steps in which a biome has carvers. */
@Mixin(BiomeGenerationSettings.class)
abstract class BiomeGenerationSettingsMixin {
	@Shadow
	@Final
	private Map<GenerationStep.Carving, HolderSet<ConfiguredWorldCarver<?>>> carvers;

	@ModifyReturnValue(method = "getCarvingStages", at = @At("RETURN"), remap = false)
	private Set<GenerationStep.Carving> ffml$ofToday(Set<GenerationStep.Carving> first) {
		return Collections.unmodifiableSet(carvers.keySet());
	}
}
