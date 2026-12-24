package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyMappingLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's own field of this name has another type. */
@Mixin(KeyMapping.class)
public interface KeyMappingAccess {
	@Accessor("MAP")
	static KeyMappingLookup ffmltest$lookup() {
		throw new AssertionError();
	}
}
