package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EntityRenderDispatcher.class)
interface EntityRenderDispatcherAccess {
	@Accessor("blockModelResolver")
	BlockModelResolver ffml$blockModelResolver();
}
