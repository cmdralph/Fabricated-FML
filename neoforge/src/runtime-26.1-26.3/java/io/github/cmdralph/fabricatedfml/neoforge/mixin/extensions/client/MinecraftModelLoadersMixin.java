package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.ModelManager;
import net.neoforged.neoforge.client.model.UnbakedModelParser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Collects mods' model loaders before models are first read; without them a model that names a loader fails. */
@Mixin(Minecraft.class)
abstract class MinecraftModelLoadersMixin {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/client/resources/model/ModelManager"))
	private ModelManager ffml$modelLoaders(ModelManager manager) {
		UnbakedModelParser.init();
		return manager;
	}
}
