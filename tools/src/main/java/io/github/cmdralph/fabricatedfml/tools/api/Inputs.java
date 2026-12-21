package io.github.cmdralph.fabricatedfml.tools.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * The classes of the jars, by internal name.
 *
 * @param platform  the platform's jars and what is nested in them and in the API jar
 * @param libraries every other jar below the library folders
 * @param leftOut   library jars that hold a copy of the game, which would hide every gap
 */
record Inputs(Map<String, byte[]> game, Map<String, byte[]> api, Map<String, byte[]> platform, Map<String, byte[]> libraries,
		List<String> leftOut) {
	static Inputs read(Options options) throws InputException {
		Map<String, byte[]> game = new TreeMap<>();
		for (Path jar : options.game()) {
			Map<String, byte[]> classes = classes(files(jar));
			if (classes.isEmpty()) throw new InputException("The game jar holds no classes: " + jar);
			classes.forEach(game::putIfAbsent);
		}
		Map<String, byte[]> apiFiles = files(options.api());
		Map<String, byte[]> api = classes(apiFiles);
		if (api.isEmpty()) throw new InputException("The API jar holds no classes: " + options.api());
		Map<String, byte[]> platform = new TreeMap<>();
		nested(options.api(), apiFiles, platform);
		for (Path jar : options.platform()) {
			Map<String, byte[]> files = files(jar);
			classes(files).forEach(platform::putIfAbsent);
			nested(jar, files, platform);
		}
		Map<String, byte[]> libraries = new TreeMap<>();
		List<String> leftOut = new ArrayList<>();
		for (Path jar : libraryJars(options.libraries())) {
			Map<String, byte[]> classes = classes(files(jar));
			if (classes.keySet().stream().anyMatch(name -> name.startsWith("net/minecraft/") || game.containsKey(name))) {
				leftOut.add(jar.getFileName().toString());
			} else {
				classes.forEach(libraries::putIfAbsent);
			}
		}
		leftOut.sort(null);
		return new Inputs(game, api, platform, libraries, List.copyOf(leftOut));
	}

	private static Map<String, byte[]> files(Path jar) throws InputException {
		if (!Files.isRegularFile(jar)) throw new InputException("No such file: " + jar);
		try {
			return Jars.read(List.of(jar));
		} catch (IOException e) {
			throw new InputException("Not a readable jar: " + jar + " (" + e.getMessage() + ")", e);
		}
	}

	/** The classes among a jar's files. Module descriptors and the versioned copies of multi-release jars are left aside. */
	private static Map<String, byte[]> classes(Map<String, byte[]> files) {
		Map<String, byte[]> classes = new TreeMap<>();
		files.forEach((path, data) -> {
			if (isClass(path)) classes.put(path.substring(0, path.length() - ".class".length()), data);
		});
		return classes;
	}

	private static boolean isClass(String path) {
		return path.endsWith(".class") && !path.startsWith("META-INF/") && !path.endsWith("module-info.class");
	}

	/** Adds the classes of the jars nested in a jar, which the platform puts on the class path with it. */
	private static void nested(Path jar, Map<String, byte[]> files, Map<String, byte[]> into) throws InputException {
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			if (!file.getKey().startsWith("META-INF/") || !file.getKey().endsWith(".jar")) continue;
			try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file.getValue()))) {
				for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
					String path = entry.getName();
					if (isClass(path)) into.putIfAbsent(path.substring(0, path.length() - ".class".length()), zip.readAllBytes());
				}
			} catch (IOException e) {
				throw new InputException("Not a readable jar: " + file.getKey() + " in " + jar + " (" + e.getMessage() + ")", e);
			}
		}
	}

	/** Whether a jar bundles other libraries in one, as installers' tools come. */
	private static boolean isBundle(Path jar) {
		String name = jar.getFileName().toString();
		return name.endsWith("-all.jar") || name.endsWith("-fatjar.jar");
	}

	/**
	 * The jars in the order their classes count: the roots as given and, below a folder, by path, so that the same folder
	 * always gives the same classes. A folder's bundles come last, or their copies, often old or cut down, would stand for
	 * the libraries themselves.
	 */
	private static List<Path> libraryJars(List<Path> roots) throws InputException {
		List<Path> jars = new ArrayList<>();
		for (Path root : roots) {
			if (Files.isRegularFile(root)) {
				jars.add(root);
				continue;
			}
			if (!Files.isDirectory(root)) throw new InputException("No such library folder or jar: " + root);
			try (Stream<Path> found = Files.walk(root)) {
				List<Path> below = found.filter(path -> path.toString().endsWith(".jar") && Files.isRegularFile(path))
						.sorted(Comparator.comparing(Inputs::isBundle).thenComparing(Comparator.naturalOrder())).toList();
				if (below.isEmpty()) throw new InputException("The library folder holds no jar: " + root);
				jars.addAll(below);
			} catch (IOException e) {
				throw new InputException("Cannot search the library folder " + root + " (" + e.getMessage() + ")", e);
			}
		}
		return jars;
	}
}
