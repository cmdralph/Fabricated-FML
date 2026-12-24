package io.github.cmdralph.fabricatedfml.forge;

import net.minecraftforge.registries.VanillaForgeRegistry;

/** A registry of the game's that knows Forge's view of it, which hears of the tags bound to it. */
public interface GameRegistryView<T> {
	void ffml$view(VanillaForgeRegistry<T> view);
}
