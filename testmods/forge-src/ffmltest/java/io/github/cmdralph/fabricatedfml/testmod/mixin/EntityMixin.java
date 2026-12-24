package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.AddedProbe;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A field and a method that Forge adds to the game's entity, shadowed, and an injection into another. */
@Mixin(Entity.class)
abstract class EntityMixin implements AddedProbe {
	// What Forge adds has its own name in the finished mod too: nothing to remap.
	@Shadow(remap = false)
	private boolean isAddedToWorld;

	@Unique
	private boolean ffmltest$told;

	@Shadow(remap = false)
	public abstract boolean isAddedToWorld();

	@Shadow(remap = false)
	public abstract void onAddedToWorld();

	@Inject(method = "onAddedToWorld", at = @At("TAIL"), remap = false)
	private void ffmltest$added(CallbackInfo info) {
		ffmltest$told = true;
	}

	@Override
	public @Nullable String ffmltest$probe() {
		if (isAddedToWorld || isAddedToWorld()) {
			return "an entity that is in no level says it is";
		}
		onAddedToWorld();
		if (!ffmltest$told) {
			return "the injection into onAddedToWorld did not run";
		}
		return isAddedToWorld && isAddedToWorld() ? null
				: "after onAddedToWorld the field is " + isAddedToWorld + " and isAddedToWorld() is " + isAddedToWorld();
	}
}
