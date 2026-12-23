package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.AddedProbe;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A field and a method that NeoForge adds to the game's entity, shadowed, and an injection into another. */
@Mixin(Entity.class)
abstract class EntityMixin implements AddedProbe {
	@Shadow
	private boolean isAddedToLevel;

	@Unique
	private boolean ffmltest$told;

	@Shadow
	public abstract boolean isAddedToLevel();

	@Shadow
	public abstract void onAddedToLevel();

	@Inject(method = "onAddedToLevel", at = @At("TAIL"))
	private void ffmltest$added(CallbackInfo info) {
		ffmltest$told = true;
	}

	@Override
	public @Nullable String ffmltest$probe() {
		if (isAddedToLevel || isAddedToLevel()) {
			return "an entity that is in no level says it is";
		}
		onAddedToLevel();
		if (!ffmltest$told) {
			return "the injection into onAddedToLevel did not run";
		}
		return isAddedToLevel && isAddedToLevel() ? null
				: "after onAddedToLevel the field is " + isAddedToLevel + " and isAddedToLevel() is " + isAddedToLevel();
	}
}
