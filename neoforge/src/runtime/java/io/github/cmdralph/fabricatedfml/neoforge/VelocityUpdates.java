package io.github.cmdralph.fabricatedfml.neoforge;

import org.jspecify.annotations.Nullable;

/** An entity type that says whether players are sent the speed of its entities. */
public interface VelocityUpdates {
	/** @param sent null to leave it to the game */
	void ffml$sendVelocity(@Nullable Boolean sent);
}
