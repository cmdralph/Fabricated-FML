package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.fabricmc.fabric.api.item.v1.FabricComponentMapBuilder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import org.spongepowered.asm.mixin.Mixin;

/**
 * NeoForge makes the builder readable, by the game's own interface, where the method of this name only reads. Fabric API's
 * also stores the default, which its callers rely on.
 */
@Mixin(DataComponentMap.Builder.class)
abstract class DataComponentMapBuilderDefaultsMixin implements FabricComponentMapBuilder {
	@Override
	public <T> T getOrDefault(DataComponentType<T> type, T defaultValue) {
		return FabricComponentMapBuilder.super.getOrDefault(type, defaultValue);
	}
}
