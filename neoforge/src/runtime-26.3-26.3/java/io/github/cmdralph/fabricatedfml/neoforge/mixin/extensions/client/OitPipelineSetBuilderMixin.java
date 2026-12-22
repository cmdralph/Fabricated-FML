package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The pipelines of a mod are named in its own namespace. */
@Mixin(OitPipelineSet.Builder.class)
abstract class OitPipelineSetBuilderMixin {
	@Shadow
	@Final
	private String locationSuffix;

	@WrapOperation(method = "build", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Builder;withLocation(Ljava/lang/String;)Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Builder;"))
	private RenderPipeline.Builder ffml$withLocation(RenderPipeline.Builder pipeline, String location, Operation<RenderPipeline.Builder> withLocation) {
		String prefix = location.substring(0, location.length() - locationSuffix.length());
		return pipeline.withLocation(((OitPipelineSet.Builder) (Object) this).locationSuffixId.withPrefix(prefix));
	}
}
