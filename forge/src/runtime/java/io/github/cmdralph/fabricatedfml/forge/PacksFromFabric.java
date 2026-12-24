package io.github.cmdralph.fabricatedfml.forge;

import java.util.List;

import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.RepositorySource;

/**
 * Forge adds a pack for each mod's files and names them among the enabled ones. Every mod here is one of Fabric Loader's,
 * whose files Fabric API serves already, so Forge's calls are brought here (see {@code runtime.rules}).
 */
public final class PacksFromFabric {
	private PacksFromFabric() {
	}

	public static void addPackFinder(PackRepository repository, RepositorySource forges) {
	}

	public static List<String> getPackNames() {
		return List.of();
	}
}
