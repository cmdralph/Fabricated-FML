package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill it; the generator can't give it a first value. */
@Mixin(EntityType.class)
abstract class EntityTypeMixin {
	public boolean onlyOpCanSetNbt;
}
