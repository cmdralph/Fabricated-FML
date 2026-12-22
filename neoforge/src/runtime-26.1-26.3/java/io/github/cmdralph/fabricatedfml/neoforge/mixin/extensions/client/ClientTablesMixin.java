package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import io.github.cmdralph.fabricatedfml.neoforge.ClientTables;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import net.neoforged.neoforge.client.model.UnbakedModelParser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Offers the {@link ClientTables} and the model loaders to the mods. */
@Mixin(Minecraft.class)
abstract class ClientTablesMixin {
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;reload()V", ordinal = 0))
	private void ffml$tables(GameConfig config, CallbackInfo info) {
		ClientTables.offer();
	}

	@Inject(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/client/resources/model/ModelManager"))
	private void ffml$modelLoaders(GameConfig config, CallbackInfo info) {
		UnbakedModelParser.init();
	}
}
