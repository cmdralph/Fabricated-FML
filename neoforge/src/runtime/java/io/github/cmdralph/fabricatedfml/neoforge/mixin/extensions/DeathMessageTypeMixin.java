package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.damagesource.DeathMessageType;
import net.neoforged.neoforge.common.damagesource.IDeathMessageProvider;
import org.spongepowered.asm.mixin.Mixin;

/** Only constants that mods add have another function than this, and no mod can add one yet. */
@Mixin(DeathMessageType.class)
abstract class DeathMessageTypeMixin {
	public IDeathMessageProvider getMessageFunction() {
		return IDeathMessageProvider.DEFAULT;
	}
}
