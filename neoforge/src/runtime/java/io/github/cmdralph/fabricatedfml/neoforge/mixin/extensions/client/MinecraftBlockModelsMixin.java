package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * NeoForge keeps what draws blocks on their own in a field, which from 26.2 on is NeoForge's and which the constructor fills.
 * Many Fabric mods have mixins there, for which the constructor may have to stay the game's, so this doesn't rely on it.
 */
@Mixin(value = Minecraft.class, priority = 500)
abstract class MinecraftBlockModelsMixin {
	@Shadow
	@Final
	private EntityRenderDispatcher entityRenderDispatcher;

	/** The game makes one and hands it to what draws entities. */
	public BlockModelResolver getBlockModelResolver() {
		return ((EntityRenderDispatcherAccess) entityRenderDispatcher).ffml$blockModelResolver();
	}
}
