package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;

import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ExtendedFluidProperties.class, remap = false)
public interface ExtendedFluidPropertiesAccess {
	@Accessor("sounds")
	Map<SoundAction, SoundEvent> ffml$sounds();
}
