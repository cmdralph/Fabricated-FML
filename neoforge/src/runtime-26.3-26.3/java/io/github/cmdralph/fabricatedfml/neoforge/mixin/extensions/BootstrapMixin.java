package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.neoforge.internal.AllParamsKeySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NeoForge checks the parameters of loot tables once mods have added theirs, itself among them. The game does it before. */
@Mixin(Bootstrap.class)
abstract class BootstrapMixin {
	@WrapWithCondition(method = "bootStrap", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/storage/loot/parameters/LootContextParamSets;validate()V"))
	private static boolean ffml$checkLater() {
		return !(LootContextParamSets.ALL_PARAMS instanceof AllParamsKeySet);
	}
}
