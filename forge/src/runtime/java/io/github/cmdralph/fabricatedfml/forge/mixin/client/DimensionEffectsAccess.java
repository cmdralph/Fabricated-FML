package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's table of dimension effects, which Fabric API adds to. */
@Mixin(DimensionSpecialEffects.class)
public interface DimensionEffectsAccess {
	@Accessor("EFFECTS")
	static Object2ObjectMap<ResourceLocation, DimensionSpecialEffects> ffml$effects() {
		throw new AssertionError();
	}
}
