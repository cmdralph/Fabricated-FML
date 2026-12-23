package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityType.Builder.class)
abstract class EntityTypeBuilderMixin {
	@ModifyReturnValue(method = "build", at = @At("RETURN"))
	private EntityType<?> ffml$onlyOp(EntityType<?> built) {
		built.onlyOpCanSetNbt = ((EntityType.Builder<?>) (Object) this).onlyOpCanSetNbt;
		return built;
	}
}
