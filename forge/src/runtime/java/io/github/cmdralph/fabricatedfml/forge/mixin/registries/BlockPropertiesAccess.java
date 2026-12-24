package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockBehaviour.Properties.class)
public interface BlockPropertiesAccess {
	/** Forge's field, for a table that is told later. */
	@Accessor(value = "lootTableSupplier", remap = false)
	Supplier<ResourceLocation> ffml$lootTableSupplier();
}
