package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.cmdralph.fabricatedfml.neoforge.VelocityUpdates;

/** What a mod sets here counts, whatever it tells the game's own methods before or after. */
@Mixin(EntityType.Builder.class)
abstract class EntityTypeBuilderTrackingMixin {
	@Shadow
	private int clientTrackingRange;
	@Shadow
	private int updateInterval;

	@Unique
	private @Nullable Integer ffml$trackingRange;
	@Unique
	private @Nullable Integer ffml$updateInterval;
	@Unique
	private @Nullable Boolean ffml$sendVelocity;

	public EntityType.Builder<?> setTrackingRange(int range) {
		ffml$trackingRange = range;
		return (EntityType.Builder<?>) (Object) this;
	}

	public EntityType.Builder<?> setUpdateInterval(int interval) {
		ffml$updateInterval = interval;
		return (EntityType.Builder<?>) (Object) this;
	}

	public EntityType.Builder<?> setShouldReceiveVelocityUpdates(boolean value) {
		ffml$sendVelocity = value;
		return (EntityType.Builder<?>) (Object) this;
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void ffml$track(ResourceKey<EntityType<?>> name, CallbackInfoReturnable<EntityType<?>> info) {
		if (ffml$trackingRange != null) clientTrackingRange = ffml$trackingRange;
		if (ffml$updateInterval != null) updateInterval = ffml$updateInterval;
	}

	@ModifyReturnValue(method = "build", at = @At("RETURN"))
	private EntityType<?> ffml$sendVelocity(EntityType<?> built) {
		((VelocityUpdates) built).ffml$sendVelocity(ffml$sendVelocity);
		return built;
	}
}
