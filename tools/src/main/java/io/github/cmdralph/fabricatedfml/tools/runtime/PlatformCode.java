package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;

import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * The platform's side of the game, for the checks that read it.
 *
 * @param lookup a class as the platform has it: of the patched game, the platform's own or the JDK's; or null
 * @param own    the platform's own classes
 */
record PlatformCode(Function<String, ClassNode> lookup, List<ClassNode> own) {
	/**
	 * @param entries the platform's jars and folders of generated classes, separated by commas
	 * @param patched the game's patched jar
	 */
	static PlatformCode read(String entries, Path patched) throws IOException {
		Map<String, byte[]> own = new TreeMap<>();
		for (String entry : entries.split(",")) {
			Path path = Path.of(entry);
			(Files.isDirectory(path) ? folder(path) : Jars.read(List.of(path))).forEach(own::putIfAbsent);
		}
		Map<String, byte[]> game = Jars.read(List.of(patched));
		Map<String, ClassNode> known = new HashMap<>();
		Function<String, ClassNode> lookup = name -> known.computeIfAbsent(name, key -> {
			byte[] data = game.containsKey(key + ".class") ? game.get(key + ".class") : own.get(key + ".class");
			if (data == null) data = jdk(key);
			return data == null ? null : MovedCalls.node(data);
		});
		return new PlatformCode(lookup, own.entrySet().stream()
				.filter(entry -> entry.getKey().endsWith(".class") && !entry.getKey().startsWith("META-INF/"))
				.map(entry -> MovedCalls.node(entry.getValue())).toList());
	}

	/** One of the game's jars: its classes by name. */
	static Map<String, byte[]> game(Path jar) throws IOException {
		Map<String, byte[]> classes = new TreeMap<>();
		Jars.read(List.of(jar)).forEach((path, data) -> {
			if (path.endsWith(".class") && !path.startsWith("META-INF/")) classes.put(path.substring(0, path.length() - ".class".length()), data);
		});
		return classes;
	}

	private static Map<String, byte[]> folder(Path folder) throws IOException {
		Map<String, byte[]> classes = new TreeMap<>();
		try (Stream<Path> all = Files.walk(folder)) {
			for (Path file : all.filter(path -> path.toString().endsWith(".class")).toList()) {
				classes.put(folder.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
			}
		}
		return classes;
	}

	private static byte[] jdk(String name) {
		try (InputStream data = ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class")) {
			return data == null ? null : data.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
