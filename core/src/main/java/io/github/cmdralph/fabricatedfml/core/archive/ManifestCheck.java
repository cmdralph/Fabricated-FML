package io.github.cmdralph.fabricatedfml.core.archive;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * What a manifest costs Java, which parses it for each jar that a class is loaded from, and each time a jar with a class path
 * is opened. It has no limits: it prints a warning for each name that is there twice, goes through all names of a section that
 * have one hash for each of them, and looks for every class of the jars that come later in every place that the class path names.
 */
public final class ManifestCheck {
	/** What Java looks for, in any case and anywhere, to tell whether there is a class path. */
	private static final byte[] CLASS_PATH = "class-path: ".getBytes(StandardCharsets.ISO_8859_1);
	/** Of one with a class path. What Java makes of it takes some twenty times as much. */
	private static final int MAX_LENGTH = 4 << 20;
	/** In one section; real ones have up to 35. */
	private static final int MAX_NAMES = 1000;
	private static final int MAX_REPEATS = 100;
	/** How many places a class path may name; those of real mods take less than 500 bytes. */
	private static final int MAX_PLACES = 100;

	private final String file;
	private final byte[] manifest;
	private final Set<String> sections = new HashSet<>();
	private final Set<String> names = new HashSet<>();
	private int repeats;

	private ManifestCheck(String file, byte[] manifest) {
		this.file = file;
		this.manifest = manifest;
	}

	/** Refuses one that costs Java more than any real one does. */
	public static void check(String file, byte[] manifest) throws ArchiveException {
		if (manifest.length > MAX_LENGTH && hasClassPath(manifest)) throw new ArchiveException("Its " + file + " has a class path and is longer than " + MAX_LENGTH + " bytes");
		new ManifestCheck(file, manifest).check();
	}

	private static boolean hasClassPath(byte[] manifest) {
		for (int start = 0; start <= manifest.length - CLASS_PATH.length; start++) {
			int same = 0;
			while (same < CLASS_PATH.length && lower(manifest[start + same]) == CLASS_PATH[same]) same++;
			if (same == CLASS_PATH.length) return true;
		}
		return false;
	}

	private static int lower(byte letter) {
		return letter >= 'A' && letter <= 'Z' ? letter + ('a' - 'A') : letter;
	}

	private void check() throws ArchiveException {
		StringBuilder line = new StringBuilder();
		boolean isMain = true;
		// Java adds a section to an earlier one of the same name.
		boolean isAgain = false;
		boolean isFirst = true;
		for (int at = 0; at < manifest.length; ) {
			int end = at;
			while (end < manifest.length && manifest[end] != '\n' && manifest[end] != '\r') end++;
			boolean isEmpty = end == at && line.isEmpty();
			line.append(new String(manifest, at, end - at, StandardCharsets.ISO_8859_1));
			at = end + (end + 1 < manifest.length && manifest[end] == '\r' && manifest[end + 1] == '\n' ? 2 : 1);
			if (isEmpty) {
				isMain = false;
				isFirst = true;
				names.clear();
				continue;
			}
			if (at < manifest.length && manifest[at] == ' ') {
				// The next line goes on with this one.
				at++;
				continue;
			}
			if (isFirst && !isMain) isAgain = !sections.add(line.toString());
			else name(line, isMain, isAgain);
			isFirst = false;
			line.setLength(0);
		}
	}

	private void name(StringBuilder line, boolean isMain, boolean isAgain) throws ArchiveException {
		int colon = line.indexOf(":");
		String name = line.substring(0, Math.max(colon, 0)).toLowerCase(Locale.ROOT);
		if ((!names.add(name) || isAgain) && ++repeats > MAX_REPEATS) throw new ArchiveException("Its " + file + " has more than " + MAX_REPEATS + " names twice");
		if (names.size() > MAX_NAMES) throw new ArchiveException("Its " + file + " has a section with more than " + MAX_NAMES + " names");
		if (isMain && name.equals("class-path") && line.substring(colon + 1).trim().split("\\s+", MAX_PLACES + 1).length > MAX_PLACES) {
			throw new ArchiveException("Its " + file + " has a class path with more than " + MAX_PLACES + " places");
		}
	}
}
