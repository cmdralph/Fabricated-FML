package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityType.class)
abstract class EntityTypeMixin {
	public boolean onlyOpCanSetNbt;

	@ModifyReturnValue(method = "onlyOpCanSetNbt", at = @At("RETURN"))
	private boolean ffml$onlyOp(boolean vanilla) {
		return vanilla || onlyOpCanSetNbt;
	}
}
