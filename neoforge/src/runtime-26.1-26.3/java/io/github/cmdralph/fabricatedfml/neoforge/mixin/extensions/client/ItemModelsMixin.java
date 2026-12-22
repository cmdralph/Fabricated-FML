package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.mojang.serialization.MapCodec;
import io.github.cmdralph.fabricatedfml.neoforge.ClientTables;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModels;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.client.event.RegisterItemModelsEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModels.class)
abstract class ItemModelsMixin {
	@Shadow
	@Final
	private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends ItemModel.Unbaked>> ID_MAPPER;

	@Inject(method = "bootstrap", at = @At("TAIL"))
	private static void ffml$offer(CallbackInfo info) {
		ClientTables.afterMods(() -> ModLoader.postEvent(new RegisterItemModelsEvent(ID_MAPPER)));
	}
}
