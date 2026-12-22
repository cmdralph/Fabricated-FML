package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.fabricmc.fabric.api.item.v1.FabricTooltipFlag;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;

/** As {@link BlockDefaultsMixin}, for tooltip flags. */
@Mixin(TooltipFlag.class)
interface TooltipFlagDefaultsMixin extends FabricTooltipFlag {
	@Override
	default boolean shouldDisplayAllInformation() {
		return FabricTooltipFlag.super.shouldDisplayAllInformation();
	}
}
