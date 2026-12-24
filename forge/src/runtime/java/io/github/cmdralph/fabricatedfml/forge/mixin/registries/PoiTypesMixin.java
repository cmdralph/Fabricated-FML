package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;
import java.util.Set;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fills the set of states with a point of interest that Forge adds, as its own version of the class does. */
@Mixin(PoiTypes.class)
abstract class PoiTypesMixin {
	@Shadow
	@Final
	private static Map<BlockState, Holder<PoiType>> TYPE_BY_STATE;

	@Shadow
	@Final
	@Mutable
	public static Set<BlockState> f_218067_;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$statesWithPoints(CallbackInfo callback) {
		f_218067_ = TYPE_BY_STATE.keySet();
	}
}
