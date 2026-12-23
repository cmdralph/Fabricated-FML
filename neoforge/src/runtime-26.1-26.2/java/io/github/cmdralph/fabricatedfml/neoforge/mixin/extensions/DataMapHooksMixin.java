package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.FuelContext;
import net.fabricmc.fabric.api.registry.FuelValueEvents;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FuelValues;
import net.neoforged.neoforge.common.DataMapHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric mods add their fuels by event where the game lists its own. A server of NeoForge's takes the list from its data
 * map instead, so the events are posted over that one.
 */
@Mixin(DataMapHooks.class)
abstract class DataMapHooksMixin {
	@WrapOperation(method = "populateFuelValues", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/entity/FuelValues$Builder;build()Lnet/minecraft/world/level/block/entity/FuelValues;"))
	private static FuelValues ffml$fabricFuels(FuelValues.Builder builder, Operation<FuelValues> original,
			@Local(argsOnly = true) RegistryAccess registries, @Local(argsOnly = true) FeatureFlagSet features) {
		FuelValueEvents.Context context = new FuelContext(registries, features, AbstractFurnaceBlockEntity.BURN_TIME_STANDARD);
		FuelValueEvents.BUILD.invoker().build(builder, context);
		FuelValueEvents.EXCLUSIONS.invoker().buildExclusions(builder, context);
		return original.call(builder);
	}
}
