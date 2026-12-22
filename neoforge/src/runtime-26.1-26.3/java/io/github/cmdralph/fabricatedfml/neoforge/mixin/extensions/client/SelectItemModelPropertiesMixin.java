package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import io.github.cmdralph.fabricatedfml.neoforge.ClientTables;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.client.event.RegisterSelectItemModelPropertyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SelectItemModelProperties.class)
abstract class SelectItemModelPropertiesMixin {
	@Shadow
	@Final
	private static ExtraCodecs.LateBoundIdMapper<Identifier, SelectItemModelProperty.Type<?, ?>> ID_MAPPER;

	@Inject(method = "bootstrap", at = @At("TAIL"))
	private static void ffml$offer(CallbackInfo info) {
		ClientTables.afterMods(() -> ModLoader.postEvent(new RegisterSelectItemModelPropertyEvent(ID_MAPPER)));
	}
}
