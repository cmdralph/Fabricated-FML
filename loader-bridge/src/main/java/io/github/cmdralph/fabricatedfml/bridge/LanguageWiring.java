package io.github.cmdralph.fabricatedfml.bridge;

import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import io.github.cmdralph.fabricatedfml.core.translate.Discovery;

/**
 * What the chosen mod languages add to the launch.
 *
 * @param classPath the jars behind the mods', in order: what redirects a language's calls, before the jar it is from
 * @param languages what the runtime library is told of them
 */
record LanguageWiring(List<Path> classPath, List<LaunchState.Language> languages) {
	/** Gives packages the version their jar's manifest names, as {@link LoaderBridge#definePackages}. */
	interface Packages {
		void define(Collection<String> packages, String version) throws ReflectiveOperationException;
	}

	/**
	 * @param overlays  what goes before a language's jar, by the jar, or null
	 * @param libraries the languages' jars and all other libraries
	 */
	static LanguageWiring of(List<Discovery.Language> chosen, Function<Path, Path> overlays, List<Discovery.Library> libraries) {
		return new LanguageWiring(classPath(chosen, overlays, libraries), chosen.stream()
				.map(language -> new LaunchState.Language(language.name(), language.version(), language.provider())).toList());
	}

	/** What the classes of the languages ask their packages for. */
	static void define(List<Discovery.Language> chosen, Packages packages) throws ReflectiveOperationException {
		for (Discovery.Language language : chosen) {
			if (language.packageVersion() != null) packages.define(language.packages(), language.packageVersion());
		}
	}

	/** The {@link #classPath} of {@link #of}, for where nothing is to be defined yet. */
	static List<Path> classPath(List<Discovery.Language> chosen, Function<Path, Path> overlays, List<Discovery.Library> libraries) {
		Set<Path> classPath = new LinkedHashSet<>();
		for (Discovery.Language language : chosen) {
			Path overlay = overlays.apply(language.jar());
			if (overlay != null) classPath.add(overlay);
		}
		libraries.forEach(library -> classPath.add(library.path()));
		return List.copyOf(classPath);
	}
}
