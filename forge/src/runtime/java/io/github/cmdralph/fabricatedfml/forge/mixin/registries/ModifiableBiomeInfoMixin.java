package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.common.world.ModifiableBiomeInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's modifiers start from a copy made with the biome. Fabric API's run before them and replace the biome's climate,
 * which the copy has to show; what else they change is in objects that the copy shares.
 */
@Mixin(value = ModifiableBiomeInfo.class, remap = false)
abstract class ModifiableBiomeInfoMixin {
	@Shadow
	@Final
	@Mutable
	private ModifiableBiomeInfo.BiomeInfo originalBiomeInfo;

	@Inject(method = "applyBiomeModifiers", at = @At("HEAD"))
	private void ffml$asFabricLeftIt(Holder<Biome> biome, List<BiomeModifier> modifiers, CallbackInfo callback) {
		Biome.ClimateSettings climate = ((BiomeAccess) (Object) biome.value()).ffml$climate();
		if (climate == originalBiomeInfo.climateSettings()) return;
		originalBiomeInfo = new ModifiableBiomeInfo.BiomeInfo(climate, originalBiomeInfo.effects(), originalBiomeInfo.generationSettings(),
				originalBiomeInfo.mobSpawnSettings());
	}
}
