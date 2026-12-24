package io.github.cmdralph.fabricatedfml.forge;

import java.util.Optional;

import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.versions.forge.ForgeVersion;

/**
 * What Forge reads of its own jar's manifest through a class's package. Fabric Loader gives packages nothing of what a
 * manifest says, and for the other versions Forge asks {@link FMLLoader} then.
 */
public final class PackageVersions {
	private PackageVersions() {
	}

	/** Takes the place of {@code JarVersionLookupHandler.getSpecificationVersion}: Forge's is its version without the last number. */
	public static Optional<String> getSpecificationVersion(Class<?> type) {
		if (type != ForgeVersion.class) return Optional.empty();
		String version = FMLLoader.versionInfo().forgeVersion();
		return Optional.of(version.substring(0, version.lastIndexOf('.')));
	}
}
