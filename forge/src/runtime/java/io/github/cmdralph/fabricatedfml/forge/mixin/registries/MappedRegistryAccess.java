package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;

import net.minecraft.core.MappedRegistry;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MappedRegistry.class)
public interface MappedRegistryAccess {
	@Accessor("frozen")
	boolean ffml$frozen();

	@Accessor("frozen")
	void ffml$setFrozen(boolean frozen);

	/** Null when the registry has no intrusive holders or is frozen. */
	@Accessor("unregisteredIntrusiveHolders")
	@Nullable Map<?, ?> ffml$unregistered();
}
