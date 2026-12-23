package io.github.cmdralph.fabricatedfml.testmod.mixin;

import java.util.Map;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiRenderer.class)
public interface GuiRendererAccess {
	@Accessor("pictureInPictureRendererPools")
	Map<?, ?> ffmltest$pools();
}
