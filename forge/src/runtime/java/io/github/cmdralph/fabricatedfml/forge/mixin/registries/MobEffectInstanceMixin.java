package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.function.Supplier;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Forge's mods read the field of a food's effects and take a supplier from each entry, as Forge's builder fills it. The
 * game's builder, which stays the game's, puts the effect itself there, where Fabric mods look for one. So an effect is a
 * supplier of itself, and both find what they expect.
 */
@Mixin(MobEffectInstance.class)
abstract class MobEffectInstanceMixin implements Supplier<MobEffectInstance> {
	@Override
	public MobEffectInstance get() {
		return (MobEffectInstance) (Object) this;
	}
}
