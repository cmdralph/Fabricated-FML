package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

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
 */
public final class LanguageOverlay {
	private static final String FILE = "overlay.jar";
	/** Real ones rewrite a class or two. Past this a jar keeps its calls as they are. */
	private static final int MAX_REWRITTEN = 16 << 20;

	private LanguageOverlay() {
	}

	/**
	 * @param jar   a language's jar, stored in the cache under its hash
	 * @param build what tells one build of Fabricated-FML from another
	 * @return the jar to put before it, or null when none of its classes calls what has to be redirected
	 */
	public static Path of(Path jar, Platform platform, TranslationCache cache, String build) throws IOException {
		String key = Hashing.sha256(String.join("\n", build, TranslationCache.nestedSha(jar), new TreeMap<>(platform.redirects()).toString()));
		String name = TranslationCache.entryName("language", key);
		TranslationCache.Entry entry = cache.lookup(name).orElse(null);
		if (entry == null) entry = cache.store(name, rewritten(jar, platform), Map.of());
		return entry.has(FILE) ? entry.file(FILE) : null;
	}

	private static Map<String, byte[]> rewritten(Path jar, Platform platform) throws IOException {
		Redirects.Targets targets = (owner, method, desc) -> platform.redirects().get(owner + "." + method + desc);
		Map<String, byte[]> changed = new LinkedHashMap<>();
		long size = 0;
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			for (String name : archive.classEntryNames()) {
				Fence.check();
				if (archive.declaredSize(name) > ClassBytesSource.MAX_PARSED) continue;
				byte[] data;
				try {
					data = archive.read(name);
				} catch (ArchiveException e) {
					continue; // the class loader can't read it either
				}
				byte[] redirected = Redirects.applyIfSafe(data, targets);
				if (redirected == data || size + redirected.length > MAX_REWRITTEN) continue;
				size += redirected.length;
				changed.put(name, redirected);
			}
		}
		if (changed.isEmpty()) return Map.of();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		DeterministicJarWriter.write(out, changed);
		return Map.of(FILE, out.toByteArray());
	}
}
