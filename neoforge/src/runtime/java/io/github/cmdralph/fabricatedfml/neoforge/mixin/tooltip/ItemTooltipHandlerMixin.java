package io.github.cmdralph.fabricatedfml.neoforge.mixin.tooltip;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.cmdralph.fabricatedfml.neoforge.ModTooltipAppenders;
import java.util.List;
import java.util.SequencedMap;
import net.minecraft.core.component.DataComponentType;
import net.neoforged.neoforge.common.tooltip.ItemTooltipHandler;
import net.neoforged.neoforge.common.tooltip.TooltipAppender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Once NeoForge has ordered the appenders, sets apart those that aren't the game's component lines. */
@Mixin(value = ItemTooltipHandler.class, remap = false)
abstract class ItemTooltipHandlerMixin {
	@Shadow
	@Final
	private static List<TooltipAppender> MIDDLE_APPENDERS;

	@ModifyExpressionValue(method = "init", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/tooltip/VanillaDataComponentTooltips;collectVanillaAppenders()Ljava/util/SequencedMap;"))
	private static SequencedMap<DataComponentType<?>, TooltipAppender> ffml$games(SequencedMap<DataComponentType<?>, TooltipAppender> games,
			@Share("games") LocalRef<List<TooltipAppender>> kept) {
		// Copied, since NeoForge goes on to fill the maps with what mods register.
		kept.set(List.copyOf(games.values()));
		return games;
	}

	@Inject(method = "init", at = @At("TAIL"))
	private static void ffml$setApart(CallbackInfo info, @Share("games") LocalRef<List<TooltipAppender>> games) {
		ModTooltipAppenders.collect(MIDDLE_APPENDERS, games.get());
	}
}
