package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Set before the data component of the same name reads it. */
@Mixin(ItemAttributeModifiers.class)
abstract class ItemAttributeModifiersMixin {
	@Shadow
	@Final
	@Mutable
	public static StreamCodec<RegistryFriendlyByteBuf, ItemAttributeModifiers> STREAM_CODEC;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$codec(CallbackInfo info) {
		STREAM_CODEC = OtherClients.attributeModifiers();
	}
}
