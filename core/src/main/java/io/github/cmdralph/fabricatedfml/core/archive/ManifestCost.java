package io.github.cmdralph.fabricatedfml.core.archive;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.StringTokenizer;

/**
 * What a manifest costs Java at most, or a signature file, which has the same form. Java parses it for each jar that a class
 * is loaded from, and keeps it, about twenty times as large. It has no limits: it prints a warning for each name that is there
 * twice, and may compare each name of a section with all others. For every class of the jars that come later it looks in every
 * place that a class path names.
 *
 * <p>All of that is one sum, counted in bytes, so that no mix of it gets past a limit.
 */
public final class ManifestCost {
	/**
	 * For a jar with all that it bundles. Real mods reach 3,000,000, and the game's jar, whose signature has lines for each file of
	 * it, 21,000,000.
	 */
	public static final long MAX = 32_000_000;
	/** For each name that is there twice. */
	private static final int WARNING = 100_000;
	/** For each place in a class path. */
	private static final int PLACE = 500_000;
	/** What Java keeps for a section and for a name beside their text. */
	private static final int SECTION = 100;
	private static final int NAME = 30;
	/** Java reads lines into a buffer of 512 bytes, and takes the end of one that just doesn't fit for an empty line. */
	private static final int CUT = 511;

	private final byte[] manifest;
	private final Set<String> sections = new HashSet<>();
	private final Set<String> names = new HashSet<>();
	private long sum;

	private ManifestCost(byte[] manifest) {
		this.manifest = manifest;
		this.sum = manifest.length;
	}

	/** Not counted much further than {@link #MAX}. */
	public static long of(byte[] manifest) {
		return new ManifestCost(manifest).count();
	}

	private long count() {
		ByteArrayOutputStream line = new ByteArrayOutputStream();
		boolean isMain = true;
		// Java adds a section to an earlier one of the same name.
		boolean isAgain = false;
		boolean isFirst = true;
		for (int start = 0; start < manifest.length && sum <= MAX; ) {
			int end = start;
			while (end < manifest.length && manifest[end] != '\n' && manifest[end] != '\r') end++;
			boolean isGoingOn = line.size() > 0;
			// The space with which a line begins that goes on with the one before isn't part of it.
			line.write(manifest, isGoingOn ? start + 1 : start, isGoingOn ? end - start - 1 : end - start);
			boolean isTwo = end + 1 < manifest.length && manifest[end] == '\r' && manifest[end + 1] == '\n' && end - start != CUT;
			start = end + (isTwo ? 2 : 1);
			if (line.size() == 0) {
				isMain = false;
				isFirst = true;
				names.clear();
				continue;
			}
			if (start < manifest.length && manifest[start] == ' ') continue;
			String text = line.toString(StandardCharsets.UTF_8);
			line.reset();
			int colon = text.indexOf(':');
			String value = text.substring(colon + 1);
			if (isFirst && !isMain) {
				sum += SECTION;
				isAgain = !sections.add(value);
			} else name(text.substring(0, Math.max(colon, 0)).toLowerCase(Locale.ROOT), isAgain);
			if (isMain && text.regionMatches(true, 0, "class-path:", 0, 11)) sum += (long) PLACE * new StringTokenizer(value).countTokens();
			isFirst = false;
		}
		return sum;
	}

	private void name(String name, boolean isAgain) {
		sum += NAME + names.size();
		if (!names.add(name) || isAgain) sum += WARNING;
	}
}
