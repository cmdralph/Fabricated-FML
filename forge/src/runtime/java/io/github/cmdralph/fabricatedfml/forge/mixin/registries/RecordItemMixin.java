package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.RecordItem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(RecordItem.class)
abstract class RecordItemMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private SoundEvent sound;
	@Final
	@Shadow(remap = false)
	private Supplier<SoundEvent> soundSupplier;

	@Override
	public void ffml$fill() {
		if (sound == null && soundSupplier != null) sound = soundSupplier.get();
	}
}
