package io.github.cmdralph.fabricatedfml.neoforge;

import net.neoforged.neoforge.client.settings.KeyMappingLookup;

/** The key mappings by key and modifier. The game's own table, which Fabric mods may read, goes by the key alone. */
public final class KeyMappings {
	public static final KeyMappingLookup LOOKUP = new KeyMappingLookup();

	private KeyMappings() {
	}
}
