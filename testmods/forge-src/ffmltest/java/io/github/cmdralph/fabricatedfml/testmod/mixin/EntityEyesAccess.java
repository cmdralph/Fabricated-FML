package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What the game notes each tick about the fluid at an entity's eyes. */
@Mixin(Entity.class)
public interface EntityEyesAccess {
	@Invoker("updateFluidOnEyes")
	void ffmltest$updateFluidOnEyes();
}
