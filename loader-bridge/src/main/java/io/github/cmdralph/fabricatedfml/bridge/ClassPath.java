package io.github.cmdralph.fabricatedfml.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.bridge.LoaderBridge.Addition;

/**
 * The one order of the jars that a launch puts on the class path, where a class or a file in several comes from the first:
 * the runtime library's, the mods' in load order, then the libraries', as a mod sees its own before a library's on
 * NeoForge. The checks read classes in the same order.
 */
final class ClassPath {
	/**
	 * A jar of the platform's in the mods folder.
	 *
	 * @param overlay  what goes before it, or null
	 * @param metadata the {@code fabric.mod.json} of each Fabric mod made of it
	 */
	record Mod(Path overlay, Path jar, List<String> metadata) {
		Mod {
			metadata = List.copyOf(metadata);
		}

		private List<Path> jars() {
			return overlay == null ? List.of(jar) : List.of(overlay, jar);
		}
	}

	private ClassPath() {
	}

	/**
	 * What the checks read classes out of: the jars of {@link #additions}, without the runtime library's.
	 *
	 * @param libraries as {@link LanguageWiring#classPath} lists them
	 */
	static List<Path> jars(List<Mod> mods, List<Path> libraries) {
		return Stream.concat(mods.stream().flatMap(mod -> mod.jars().stream()), libraries.stream()).toList();
	}

	/**
	 * What Fabric Loader is handed, which puts the jars on the class path in this order.
	 *
	 * @param libraryMetadata of the mod that holds the libraries; not read where there are none
	 */
	static List<Addition> additions(Addition runtime, List<Mod> mods, String libraryMetadata, List<Path> libraries) {
		List<Addition> additions = new ArrayList<>();
		additions.add(runtime);
		for (Mod mod : mods) {
			for (String text : mod.metadata()) additions.add(new Addition(text, mod.jars()));
		}
		if (!libraries.isEmpty()) additions.add(new Addition(libraryMetadata, libraries));
		return additions;
	}
}
