package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.world.flag.FeatureFlagSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge has a format for data and one for resources in place of the game's one, which Fabric mods read. */
@Mixin(value = Pack.Info.class, priority = 500)
abstract class PackInfoMixin {
	@Shadow
	@Final
	@Mutable
	private int format;

	// Named in Intermediary: Forge's constructor is in no mapping.
	@Inject(method = "<init>(Lnet/minecraft/class_2561;IILnet/minecraft/class_7699;Z)V", at = @At("TAIL"), remap = false)
	private void ffml$format(Component description, int dataFormat, int resourceFormat, FeatureFlagSet features, boolean hidden, CallbackInfo ci) {
		format = dataFormat;
	}
}
