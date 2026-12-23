package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.server.packs.metadata.MetadataSectionType;

/**
 * The metadata sections that the atlas being listed asks for, which NeoForge passes down to its sprite sources. The
 * game's methods between the two, kept for Fabric API's changes, have no parameter for them.
 */
public final class SpriteMetadata {
	public static final ScopedValue<Set<MetadataSectionType<?>>> ADDITIONAL = ScopedValue.newInstance();

	private SpriteMetadata() {
	}

	/** The listing of an atlas's sources, run with what the atlas asks for. */
	public static <T> Supplier<T> around(Set<MetadataSectionType<?>> additional, Supplier<T> listing) {
		return additional.isEmpty() ? listing : () -> ScopedValue.where(ADDITIONAL, additional).call(listing::get);
	}
}
