package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A Forge mod may name its shader {@code mod:name} to the game's constructor, which Forge's takes as that mod's file.
 * Fabric API does so for its own shaders only. Applied after Fabric API's, which leaves nothing for this to change.
 */
@Mixin(value = ShaderInstance.class, priority = 1500)
abstract class ShaderInstanceMixin {
	@ModifyArg(method = "<init>(Lnet/minecraft/server/packs/resources/ResourceProvider;Ljava/lang/String;Lcom/mojang/blaze3d/vertex/VertexFormat;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;<init>(Ljava/lang/String;)V"))
	private static String ffml$modsFile(String file) {
		int colon = file.indexOf(':');
		if (colon < 0 || !file.startsWith("shaders/core/")) return file;
		return file.substring("shaders/core/".length(), colon) + ":shaders/core/" + file.substring(colon + 1);
	}
}
