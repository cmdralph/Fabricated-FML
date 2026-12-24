package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;

/**
 * The files of jars and folders, listed at once and read when asked for: the game and its class path are large, and a check
 * of mixins reads few of their classes. The first that has a path wins.
 */
final class ClassFiles implements ClassBytesSource, AutoCloseable {
	private static final String CLASS = ".class";

	@FunctionalInterface
	private interface File {
		byte[] read() throws IOException;
	}

	private final Map<String, File> files = new TreeMap<>();
	private final Map<String, byte[]> read = new HashMap<>();
	private final List<ZipFile> open = new java.util.ArrayList<>();

	/** @param paths jars and folders; one that isn't there is passed over, as a build names folders that it never made */
	static ClassFiles of(List<Path> paths) throws IOException {
		ClassFiles files = new ClassFiles();
		for (Path path : paths) {
			if (Files.isDirectory(path)) files.folder(path);
			else if (Files.isRegularFile(path)) files.jar(path);
		}
		return files;
	}

	private void folder(Path folder) throws IOException {
		try (Stream<Path> found = Files.walk(folder)) {
			for (Path file : found.filter(Files::isRegularFile).toList()) {
				files.putIfAbsent(folder.relativize(file).toString().replace(java.io.File.separatorChar, '/'), () -> Files.readAllBytes(file));
			}
		}
	}

	private void jar(Path jar) throws IOException {
		ZipFile zip = new ZipFile(jar.toFile());
		open.add(zip);
		for (ZipEntry entry : zip.stream().filter(one -> !one.isDirectory()).toList()) {
			files.putIfAbsent(entry.getName(), () -> {
				try (var in = zip.getInputStream(entry)) {
					return in.readAllBytes();
				}
			});
		}
	}

	/** The paths of all files. */
	Set<String> paths() {
		return files.keySet();
	}

	/** @return the file, or null where there is none */
	byte[] file(String path) throws IOException {
		byte[] data = read.get(path);
		File file = data == null ? files.get(path) : null;
		if (file == null) return data;
		data = file.read();
		read.put(path, data);
		return data;
	}

	@Override
	public byte[] read(String name) throws IOException {
		return file(name + CLASS);
	}

	@Override
	public boolean contains(String name) {
		return files.containsKey(name + CLASS);
	}

	/** The packages that have classes among those of these files that are wanted. */
	Set<String> packages(Predicate<String> wanted) {
		Set<String> packages = new HashSet<>();
		for (String path : files.keySet()) {
			if (path.endsWith(CLASS) && wanted.test(path)) packages.add(path.substring(0, Math.max(path.lastIndexOf('/'), 0)));
		}
		return packages;
	}

	@Override
	public void close() throws IOException {
		for (ZipFile zip : open) zip.close();
	}
}
