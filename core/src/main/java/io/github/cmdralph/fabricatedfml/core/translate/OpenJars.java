package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;

/** Jars to read classes out of. A class in several comes from the first, as at runtime. */
public final class OpenJars implements ClassBytesSource {
	private static final String SUFFIX = ".class";
	/** Far larger than any real class. */
	private static final int MAX_CLASS = 16 << 20;

	private final Map<Path, SafeArchive> byPath = new HashMap<>();
	private final Map<String, SafeArchive> classes = new HashMap<>();

	/** @param pool what they are opened in; one that can't be opened is left out */
	public OpenJars(List<Path> jars, JarPool pool) {
		for (Path jar : jars) {
			SafeArchive archive = pool.open(jar);
			if (archive == null) continue;
			byPath.put(jar, archive);
			for (String entry : archive.classEntryNames()) classes.putIfAbsent(entry.substring(0, entry.length() - SUFFIX.length()), archive);
		}
	}

	/** One of the jars given at the start; null when it could not be opened. */
	public SafeArchive get(Path jar) {
		return byPath.get(jar);
	}

	/** The one of the jars a class is taken from, or null. */
	SafeArchive from(String internalName) {
		return classes.get(internalName);
	}

	/** The internal names of all classes. */
	public Set<String> names() {
		return Collections.unmodifiableSet(classes.keySet());
	}

	@Override
	public byte[] read(String internalName) throws IOException {
		SafeArchive archive = classes.get(internalName);
		return archive == null ? null : archive.read(internalName + SUFFIX, MAX_CLASS);
	}
}
