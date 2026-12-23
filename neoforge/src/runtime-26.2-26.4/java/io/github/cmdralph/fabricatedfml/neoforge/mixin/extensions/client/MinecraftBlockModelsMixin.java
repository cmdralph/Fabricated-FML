package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Minecraft.class)
abstract class MinecraftBlockModelsMixin {
	@Shadow
	@Final
	private EntityRenderDispatcher entityRenderDispatcher;

	/** The game makes one and hands it to what draws entities. */
	public BlockModelResolver getBlockModelResolver() {
		return ((EntityRenderDispatcherAccess) entityRenderDispatcher).ffml$blockModelResolver();
	}
}
