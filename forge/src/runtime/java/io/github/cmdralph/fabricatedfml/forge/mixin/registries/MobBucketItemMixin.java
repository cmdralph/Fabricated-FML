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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MobBucketItem.class, priority = 500)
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

	/**
	 * Forge's form of the game's constructor wraps what it is given in suppliers and leaves the game's fields empty, which
	 * Fabric mods read. Its suppliers only give those back, so they can be asked at once.
	 */
	@Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/material/Fluid;"
			+ "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/world/item/Item$Properties;)V", at = @At("TAIL"))
	private void ffml$asTheGame(CallbackInfo info) {
		ffml$fill();
	}
}
