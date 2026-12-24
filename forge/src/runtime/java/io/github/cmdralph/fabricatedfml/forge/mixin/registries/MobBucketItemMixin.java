package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.MobBucketItem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(MobBucketItem.class)
abstract class MobBucketItemMixin extends BucketItemMixin implements SuppliedContent {
	@Final
	@Mutable
	@Shadow
	private EntityType<?> type;
	@Final
	@Mutable
	@Shadow
	private SoundEvent emptySound;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends EntityType<?>> entityTypeSupplier;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends SoundEvent> emptySoundSupplier;

	@Override
	public void ffml$fill() {
		super.ffml$fill();
		if (type == null && entityTypeSupplier != null) type = entityTypeSupplier.get();
		if (emptySound == null && emptySoundSupplier != null) emptySound = emptySoundSupplier.get();
	}
}
