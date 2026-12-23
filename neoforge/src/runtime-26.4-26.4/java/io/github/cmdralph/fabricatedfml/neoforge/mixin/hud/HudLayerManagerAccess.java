package io.github.cmdralph.fabricatedfml.neoforge.mixin.hud;

import java.util.List;
import net.neoforged.neoforge.client.gui.HudLayerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = HudLayerManager.class, remap = false)
public interface HudLayerManagerAccess {
	@Accessor("layers")
	List<HudLayerManager.NamedLayer> ffml$layers();

	@Accessor("initialized")
	boolean ffml$initialized();
}
