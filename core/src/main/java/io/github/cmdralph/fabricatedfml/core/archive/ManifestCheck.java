package io.github.cmdralph.fabricatedfml.core.archive;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Each time a jar is opened, Java parses its manifest: the main section if that speaks of versions, and all of it if it has a
 * class path. It does so however long it is, prints a warning for each name that is there twice, and then looks for every
 * class it doesn't find elsewhere in every place that the class path names.
 */
final class ManifestCheck {
	/** What Java looks for, in any case and anywhere. */
	private static final byte[] CLASS_PATH = "class-path: ".getBytes(StandardCharsets.ISO_8859_1);
	private static final byte[] VERSIONS = "multi-release: true".getBytes(StandardCharsets.ISO_8859_1);
	/** Of the main section. Those of real libraries have up to 24 KB. */
	private static final int MAX_MAIN = 256 << 10;
	/** What Java makes of a manifest takes some twenty times its length. */
	private static final int MAX_LENGTH = 4 << 20;
	private static final int MAX_REPEATS = 100;

	private ManifestCheck() {
	}

	/** Refuses one that costs Java more than any real one does. */
	static void check(String name, byte[] manifest) throws ArchiveException {
		boolean isWhole = has(manifest, CLASS_PATH);
		if (!isWhole && !has(manifest, VERSIONS)) return;
		int main = mainSection(manifest);
		int length = isWhole ? manifest.length : main;
		if (main > MAX_MAIN || length > MAX_LENGTH) throw new ArchiveException("Its " + name + " is too long");
		if (repeats(new String(manifest, 0, length, StandardCharsets.ISO_8859_1)) > MAX_REPEATS) {
			throw new ArchiveException("Its " + name + " has more than " + MAX_REPEATS + " names twice");
		}
	}

	private static boolean has(byte[] manifest, byte[] letters) {
		for (int start = 0; start <= manifest.length - letters.length; start++) {
			int same = 0;
			while (same < letters.length && lower(manifest[start + same]) == letters[same]) same++;
			if (same == letters.length) return true;
		}
		return false;
	}

	private static int lower(byte letter) {
		return letter >= 'A' && letter <= 'Z' ? letter + ('a' - 'A') : letter;
	}

	/** How many bytes come before the first empty line. */
	private static int mainSection(byte[] manifest) {
		int line = 0;
		for (int i = 0; i < manifest.length; i++) {
			if (manifest[i] != '\n' && manifest[i] != '\r') continue;
			if (i == line) return i;
			if (manifest[i] == '\r' && i + 1 < manifest.length && manifest[i + 1] == '\n') i++;
			line = i + 1;
		}
		return manifest.length;
	}

	/** How often Java would warn of a name. */
	private static int repeats(String manifest) {
		Set<String> sections = new HashSet<>();
		Set<String> names = new HashSet<>();
		boolean isMain = true;
		int repeats = 0;
		// A line that begins with a space goes on with the one before.
		for (String line : manifest.replaceAll("\\r\\n?", "\n").replace("\n ", "").split("\n", -1)) {
			if (line.isEmpty()) {
				isMain = false;
				names.clear();
				continue;
			}
			int colon = Math.max(line.indexOf(':'), 0);
			boolean isRepeated = !names.add(line.substring(0, colon).toLowerCase(Locale.ROOT));
			// Java adds a section to an earlier one of the same name.
			if (!isMain && names.size() == 1 && !isRepeated) isRepeated = !sections.add(line.substring(colon));
			if (isRepeated) repeats++;
		}
		return repeats;
	}
}
