package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BucketItem.class)
abstract class BucketItemMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private Fluid content;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends Fluid> fluidSupplier;

	@Override
	public void ffml$fill() {
		if (content == null && fluidSupplier != null) content = fluidSupplier.get();
	}
}
