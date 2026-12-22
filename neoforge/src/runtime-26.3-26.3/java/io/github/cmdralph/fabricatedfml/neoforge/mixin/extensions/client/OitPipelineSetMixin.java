package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(OitPipelineSet.class)
abstract class OitPipelineSetMixin {
	public static OitPipelineSet.Builder builder(Identifier locationSuffix, RenderPipeline.Builder builder) {
		return new OitPipelineSet.Builder(builder.buildSnippet(), locationSuffix);
	}
}
