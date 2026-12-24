package io.github.cmdralph.fabricatedfml.testmod;

import org.jetbrains.annotations.Nullable;

/** What the mixin into the game's entity answers, which only it can see. */
public interface AddedProbe {
	/** Null if the mixin reaches what Forge adds to the entity, or what it found instead. */
	@Nullable String ffmltest$probe();
}
