package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.opengl.DirectStateAccess;
import com.mojang.blaze3d.opengl.GlTextureView;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.TextureFormat;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** What a render target needs for a stencil. */
final class Stencils {
	private Stencils() {
	}

	/** The depth texture has a stencil, and the framebuffer that the game draws to has it attached as one. */
	static @Nullable String find(RenderTarget target) throws ReflectiveOperationException {
		TextureFormat format = target.getDepthTexture().getFormat();
		if (!format.hasStencilAspect()) {
			return "the main render target's depth format " + format + " has no stencil";
		}
		Object backend = RenderCheck.field(RenderSystem.getDevice(), "backend");
		int drawn = ((GlTextureView) target.getColorTextureView()).getFbo((DirectStateAccess) RenderCheck.field(backend, "directStateAccess"),
				target.getDepthTexture());
		int before = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, drawn);
		int attached = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_READ_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT,
				GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, before);
		return attached == GL11.GL_TEXTURE ? null : "the main render target is drawn to without its stencil";
	}
}
