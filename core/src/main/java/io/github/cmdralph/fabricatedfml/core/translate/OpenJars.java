package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;

/** Jars that stay open while classes are read out of them. A class in several comes from the first, as at runtime. */
public final class OpenJars implements ClassBytesSource, Closeable {
	private static final String SUFFIX = ".class";

	private final List<SafeArchive> archives = new ArrayList<>();
	private final Map<Path, SafeArchive> byPath = new HashMap<>();
	private final Map<String, SafeArchive> classes = new HashMap<>();

	/** Jars that were opened before; one that can't be any more, as another program changed it, is left out. */
	public OpenJars(List<Path> jars) {
		for (Path jar : jars) {
			SafeArchive archive;
			try {
				archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS);
			} catch (IOException e) {
				continue;
			}
			archives.add(archive);
			byPath.put(jar, archive);
			for (String entry : archive.classEntryNames()) classes.putIfAbsent(entry.substring(0, entry.length() - SUFFIX.length()), archive);
		}
	}

	/** One of the jars given at the start; null when it could not be opened. */
	public SafeArchive get(Path jar) {
		return byPath.get(jar);
	}

	/** Whether a class is taken from this one of the jars. */
	boolean isFrom(SafeArchive jar, String internalName) {
		return classes.get(internalName) == jar;
	}

	/** The internal names of all classes. */
	public Set<String> names() {
		return Collections.unmodifiableSet(classes.keySet());
	}

	@Override
	public byte[] read(String internalName) throws IOException {
		SafeArchive archive = classes.get(internalName);
		return archive == null ? null : archive.read(internalName + SUFFIX);
	}

	@Override
	public void close() throws IOException {
		IOException failure = null;
		for (SafeArchive archive : archives) {
			try {
				archive.close();
			} catch (IOException e) {
				failure = e;
			}
		}
		if (failure != null) throw failure;
	}
}
