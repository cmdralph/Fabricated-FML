package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Recipes' displays, and those nested in them, are all written with the one codec that is made here. */
@Mixin(SlotDisplay.class)
public interface SlotDisplayMixin {
	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/codec/StreamCodec;dispatch(Ljava/util/function/Function;Ljava/util/function/Function;)Lnet/minecraft/network/codec/StreamCodec;"))
	private static StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> ffml$codec(
			StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> codec) {
		return OtherClients.slotDisplays(codec);
	}
}
