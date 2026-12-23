package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.Redirects;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;

/**
 * A language loader makes its mods' containers with the platform's module layers, which Fabric Loader doesn't have. The
 * classes of its jar that call them are rewritten into a jar of their own, which goes before it on the class path.
 *
 * <p>A new one stays in memory until it is to be kept. Nothing is kept of a jar in the mods folder that runs out of time,
 * or the next launch would get further with it.
 *
 * @param name  of its entry in the cache
 * @param known the entry the cache has, or null
 * @param draft what is to be stored there when it has none
 */
record LanguageOverlay(String name, TranslationCache.Entry known, TranslationCache.Draft draft) {
	private static final String FILE = "overlay.jar";
	/** Real ones rewrite a class or two. Past this a jar keeps its calls as they are. */
	private static final int MAX_REWRITTEN = 16 << 20;
	/** The first version of Java for which a jar may have classes of its own. */
	private static final int FIRST_VERSIONED = 9;

	/**
	 * @param jar   a language's jar, stored in the cache under its hash
	 * @param build what tells one build of Fabricated-FML from another
	 */
	static LanguageOverlay of(Path jar, Platform platform, TranslationCache cache, String build) throws IOException {
		// Which of a class's copies Java loads depends on its version.
		String key = Hashing.sha256(String.join("\n", build, String.valueOf(Runtime.version().feature()), TranslationCache.nestedSha(jar),
				new TreeMap<>(platform.redirects()).toString()));
		String name = TranslationCache.entryName("language", key);
		TranslationCache.Entry known = cache.lookup(name).orElse(null);
		return new LanguageOverlay(name, known, known == null ? TranslationCache.draft(rewritten(jar, platform), Map.of()) : null);
	}

	/** How many bytes it holds in memory until it is kept. */
	long size() {
		return draft == null ? 0 : draft.files().values().stream().mapToLong(file -> file.length).sum();
	}

	/** @return the jar to put before the language's, or null when none of its classes calls what has to be redirected */
	Path keep(TranslationCache cache) {
		TranslationCache.Entry entry = known != null ? known : cache.store(name, draft);
		return entry.has(FILE) ? entry.file(FILE) : null;
	}

	private static Map<String, byte[]> rewritten(Path jar, Platform platform) throws IOException {
		Redirects.Targets targets = (owner, method, desc) -> platform.redirects().get(owner + "." + method + desc);
		Map<String, byte[]> changed;
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			changed = rewritten(archive, archive.classEntryNames(), targets);
		}
		if (changed.isEmpty()) return Map.of();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		DeterministicJarWriter.write(out, changed);
		return Map.of(FILE, out.toByteArray());
	}

	/** Where Java looks for a class of the jar, first in what is there for newer versions of it. */
	private static List<String> folders(SafeArchive jar) throws IOException {
		Attributes manifest = Discovery.manifest(jar);
		if (manifest == null || !"true".equalsIgnoreCase(manifest.getValue(Attributes.Name.MULTI_RELEASE))) return List.of("");
		return Stream.concat(IntStream.iterate(Runtime.version().feature(), java -> java >= FIRST_VERSIONED, java -> java - 1)
				.mapToObj(java -> "META-INF/versions/" + java + "/"), Stream.of("")).toList();
	}

	/** Those of a jar's classes that change, by their names. Of one with several copies it is the one Java would load here. */
	static Map<String, byte[]> rewritten(SafeArchive jar, Collection<String> classes, Redirects.Targets targets) throws IOException {
		Map<String, byte[]> changed = new LinkedHashMap<>();
		List<String> folders = folders(jar);
		long size = 0;
		for (String name : classes) {
			Fence.check();
			String entry = folders.stream().map(folder -> folder + name).filter(jar::contains).findFirst().orElse(name);
			if (jar.declaredSize(entry) > ClassBytesSource.MAX_PARSED) continue;
			byte[] data;
			try {
				data = jar.read(entry);
			} catch (ArchiveException e) {
				continue; // the class loader can't read it either
			}
			byte[] redirected = Redirects.applyIfSafe(data, targets);
			if (redirected == data || size + redirected.length > MAX_REWRITTEN) continue;
			size += redirected.length;
			changed.put(name, redirected);
		}
		return changed;
	}
}
