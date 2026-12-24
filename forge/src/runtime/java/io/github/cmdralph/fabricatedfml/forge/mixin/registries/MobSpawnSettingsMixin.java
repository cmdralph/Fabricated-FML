package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge tells which mobs a biome names from the maps it was made with. Fabric API's biome modifications put other maps in
 * their place, and Forge copies each biome after that.
 */
@Mixin(MobSpawnSettings.class)
abstract class MobSpawnSettingsMixin {
	@Shadow
	@Final
	private Map<MobCategory, WeightedRandomList<MobSpawnSettings.SpawnerData>> spawners;
	@Shadow
	@Final
	private Map<EntityType<?>, MobSpawnSettings.MobSpawnCost> mobSpawnCosts;

	@ModifyReturnValue(method = "getSpawnerTypes", at = @At("RETURN"), remap = false)
	private Set<MobCategory> ffml$ofToday(Set<MobCategory> first) {
		return Collections.unmodifiableSet(spawners.keySet());
	}

	@ModifyReturnValue(method = "getEntityTypes", at = @At("RETURN"), remap = false)
	private Set<EntityType<?>> ffml$costsOfToday(Set<EntityType<?>> first) {
		return Collections.unmodifiableSet(mobSpawnCosts.keySet());
	}
}
