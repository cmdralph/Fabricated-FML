package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerPotBlock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(FlowerPotBlock.class)
abstract class FlowerPotBlockMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private Block content;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends Block> flowerDelegate;

	@Override
	public void ffml$fill() {
		if (content == null && flowerDelegate != null) content = flowerDelegate.get();
	}
}
