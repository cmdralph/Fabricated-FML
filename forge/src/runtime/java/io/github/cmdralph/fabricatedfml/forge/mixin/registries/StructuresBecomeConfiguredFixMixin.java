package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.datafix.fixes.StructuresBecomeConfiguredFix;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Mods' conversions of the structures in an old world; the method stays the game's for Fabric API. */
@Mixin(StructuresBecomeConfiguredFix.class)
abstract class StructuresBecomeConfiguredFixMixin {
	@WrapOperation(method = "findUpdatedStructureType",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$modConversion(Map<?, ?> conversions, Object structure, Operation<Object> original) {
		Object conversion = original.call(conversions, structure);
		return conversion != null ? conversion : ForgeHooks.getStructureConversion((String) structure);
	}
}
