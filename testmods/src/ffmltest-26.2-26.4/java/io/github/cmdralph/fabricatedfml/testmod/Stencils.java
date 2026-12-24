package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.pipeline.RenderTarget;
import org.jspecify.annotations.Nullable;

/** What a render target needs for a stencil. */
final class Stencils {
	private Stencils() {
	}

	static @Nullable String find(RenderTarget target) throws ReflectiveOperationException {
		// The class of the formats is not in the same package on every version.
		Enum<?> format = target.getDepthTexture().getFormat();
		return (boolean) format.getDeclaringClass().getMethod("hasStencilAspect").invoke(format) ? null
				: "the main render target's depth format " + format + " has no stencil";
	}
}
