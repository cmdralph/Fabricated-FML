package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;

/** Reads whole jars into memory. For the build's own trusted inputs; mods go through SafeArchive. */
public final class Jars {
	private Jars() {
	}

	/** Every file of the jars by path; the first jar that has a path wins. */
	public static Map<String, byte[]> read(List<Path> jars) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		for (Path jar : jars) {
			try (ZipFile zip = new ZipFile(jar.toFile())) {
				for (ZipEntry entry : zip.stream().filter(e -> !e.isDirectory()).toList()) {
					if (files.containsKey(entry.getName())) continue;
					files.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
				}
			}
		}
		return files;
	}

	public static ClassBytesSource classes(Map<String, byte[]> files) {
		return name -> files.get(name + ".class");
	}
}
