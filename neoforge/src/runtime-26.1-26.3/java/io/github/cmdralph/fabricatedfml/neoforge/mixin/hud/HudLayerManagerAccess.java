package io.github.cmdralph.fabricatedfml.neoforge.mixin.hud;

import java.util.List;
import net.neoforged.neoforge.client.gui.GuiLayerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = GuiLayerManager.class, remap = false)
public interface HudLayerManagerAccess {
	@Accessor("layers")
	List<GuiLayerManager.NamedLayer> ffml$layers();

	@Accessor("initialized")
	boolean ffml$initialized();
}
