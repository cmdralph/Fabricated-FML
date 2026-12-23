package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.EntityType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.VelocityUpdates;

@Mixin(EntityType.class)
abstract class EntityTypeVelocityMixin implements VelocityUpdates {
	@Unique
	private @Nullable Boolean ffml$sent;

	@Override
	public void ffml$sendVelocity(@Nullable Boolean sent) {
		ffml$sent = sent;
	}

	@ModifyReturnValue(method = "hasUpdateInterval", at = @At("RETURN"))
	private boolean ffml$sendsVelocity(boolean vanilla) {
		return ffml$sent == null ? vanilla : ffml$sent;
	}
}
