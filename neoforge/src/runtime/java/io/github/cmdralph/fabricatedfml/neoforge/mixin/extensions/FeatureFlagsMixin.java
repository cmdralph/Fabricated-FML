package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.flag.FeatureFlagRegistry;
import net.minecraft.world.flag.FeatureFlags;
import net.neoforged.neoforge.common.util.flag.FeatureFlagLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Reads the mods' flags before the game closes the list. */
@Mixin(FeatureFlags.class)
abstract class FeatureFlagsMixin {
	@WrapOperation(method = "<clinit>", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/flag/FeatureFlagRegistry$Builder;build()Lnet/minecraft/world/flag/FeatureFlagRegistry;"))
	private static FeatureFlagRegistry ffml$modded(FeatureFlagRegistry.Builder builder, Operation<FeatureFlagRegistry> build) {
		FeatureFlagLoader.loadModdedFlags(builder);
		return build.call(builder);
	}
}
