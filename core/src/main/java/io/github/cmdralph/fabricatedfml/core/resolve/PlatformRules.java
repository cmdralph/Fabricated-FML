package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;

/**
 * Where the platforms' loaders check and order mods differently.
 *
 * @param dialect          whose order of jars this is
 * @param versionOverrides other versions that a range is tried against, by {@code mod.<id>} or {@code languageloader.<id>}
 */
public record PlatformRules(Dialect dialect, Map<String, List<String>> versionOverrides) {
	/** NeoForge's order, and every range by itself. */
	static final PlatformRules PLAIN = new PlatformRules(Dialect.NEOFORGE, Map.of());

	/** @param kind {@code mod} or {@code languageloader} */
	public boolean inRange(String kind, String id, String range, String present) throws MetadataException {
		return Versions.matches(range, present, versionOverrides.getOrDefault(kind + "." + id, List.of()));
	}
}
