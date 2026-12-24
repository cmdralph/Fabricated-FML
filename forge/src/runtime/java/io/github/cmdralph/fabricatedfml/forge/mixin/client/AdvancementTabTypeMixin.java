package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * As Forge's initialiser: how many tabs a page of advancements holds, which Forge's screen divides by. Added up as the
 * four kinds are made, since the class can't be named from here.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.advancements.AdvancementTabType")
abstract class AdvancementTabTypeMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private static int MAX_TABS;

	@Shadow
	@Final
	private int max;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$count(CallbackInfo ci) {
		MAX_TABS += max;
	}
}
