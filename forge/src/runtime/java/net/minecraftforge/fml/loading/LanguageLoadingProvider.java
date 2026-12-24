/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import static net.minecraftforge.fml.loading.LogMarkers.LOADING;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.forge.Languages;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;
import net.minecraftforge.forgespi.language.IModLanguageProvider;
import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.slf4j.Logger;

/**
 * FML's own languages and those Fabricated-FML chose among the jars', instead of all that the class path lists: two jars may
 * bring the same language, and FML would not see one that a mod's jar lists. The versions are given here, as no jar of the
 * runtime library names one.
 */
public class LanguageLoadingProvider {
	private static final Logger LOGGER = LogUtils.getLogger();
	private final List<IModLanguageProvider> languageProviders = new ArrayList<>();
	private final Map<String, ArtifactVersion> versions = new HashMap<>();
	private final Map<String, IModLanguageProvider> byName = new HashMap<>();

	LanguageLoadingProvider() {
		Languages.all().forEach((provider, version) -> {
			languageProviders.add(provider);
			byName.put(provider.name(), provider);
			versions.put(provider.name(), new DefaultArtifactVersion(version));
		});
	}

	public void forEach(Consumer<IModLanguageProvider> consumer) {
		languageProviders.forEach(consumer);
	}

	public <T> Stream<T> applyForEach(Function<IModLanguageProvider, T> function) {
		return languageProviders.stream().map(function);
	}

	public IModLanguageProvider findLanguage(ModFile file, String modLoader, VersionRange modLoaderVersion) {
		IModLanguageProvider provider = byName.get(modLoader);
		if (provider == null) {
			LOGGER.error(LOADING, "Missing language {} version {} wanted by {}", modLoader, modLoaderVersion, file.getFileName());
			throw missing("Missing language " + modLoader, modLoader, modLoaderVersion, file, "null");
		}
		ArtifactVersion version = versions.get(modLoader);
		if (!VersionSupportMatrix.testVersionSupportMatrix(modLoaderVersion, modLoader, "languageloader",
				(id, range) -> range.containsVersion(version))) {
			LOGGER.error(LOADING, "Missing language {} version {} wanted by {}, found {}", modLoader, modLoaderVersion, file.getFileName(), version);
			throw missing("Missing language " + modLoader + " matching range " + modLoaderVersion + " found " + version, modLoader, modLoaderVersion,
					file, version);
		}
		return provider;
	}

	private static EarlyLoadingException missing(String message, String modLoader, VersionRange wanted, ModFile file, Object found) {
		return new EarlyLoadingException(message, null,
				List.of(new EarlyLoadingException.ExceptionData("fml.language.missingversion", modLoader, wanted, file.getFileName(), found)));
	}
}
