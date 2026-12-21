package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.Map;

/**
 * What is there besides the candidates.
 *
 * @param provided id to version of the game, the platform and its language loader
 * @param fabric   id to version of the installed Fabric mods
 * @param loaders  language loader name to version
 */
public record Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders) {
	public Environment {
		provided = Map.copyOf(provided);
		fabric = Map.copyOf(fabric);
		loaders = Map.copyOf(loaders);
	}
}
