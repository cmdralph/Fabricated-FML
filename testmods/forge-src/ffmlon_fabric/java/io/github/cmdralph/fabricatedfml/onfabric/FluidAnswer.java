package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/** What this mod's mixin saw the game answer last. */
public final class FluidAnswer {
	/** The tag of the fluid that an entity was found in, or null when it was in none. */
	public static @Nullable TagKey<Fluid> last;

	private FluidAnswer() {
	}
}
