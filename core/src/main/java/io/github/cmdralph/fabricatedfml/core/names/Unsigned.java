package io.github.cmdralph.fabricatedfml.core.names;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** A signed jar without its signature, which no changed class would pass. */
final class Unsigned {
	private static final String META_INF = "META-INF/";
	private static final List<String> SIGNATURE = List.of(".SF", ".DSA", ".RSA", ".EC");
	private static final Pattern LINES = Pattern.compile("(?<=\n)|(?<=\r)(?!\n)");

	private Unsigned() {
	}

	/** Whether an entry is one of the files of a signature. */
	static boolean isSignature(String entry) {
		if (!entry.regionMatches(true, 0, META_INF, 0, META_INF.length())) return false;
		String file = entry.substring(META_INF.length());
		if (file.indexOf('/') >= 0) return false;
		return file.regionMatches(true, 0, "SIG-", 0, 4)
				|| SIGNATURE.stream().anyMatch(end -> file.regionMatches(true, file.length() - end.length(), end, 0, end.length()));
	}

	/**
	 * The manifest without the digests of the entries. The main section stays byte for byte, as does what else is said
	 * about an entry; a section that only had digests goes. Without digests it is {@code manifest} itself.
	 */
	static byte[] manifest(byte[] manifest) {
		// One byte is one character, so nothing that stays is changed.
		String text = new String(manifest, StandardCharsets.ISO_8859_1);
		StringBuilder kept = new StringBuilder(text.length());
		StringBuilder section = new StringBuilder();
		boolean isMain = true;
		boolean isWorthKeeping = false;
		boolean isDigest = false;
		boolean isFound = false;
		for (String line : LINES.split(text)) {
			boolean isBlank = line.startsWith("\r") || line.startsWith("\n");
			if (isMain) {
				kept.append(line);
				isMain = !isBlank;
				continue;
			}
			// A line that starts with a space carries on the one before it.
			if (!line.startsWith(" ")) {
				int colon = line.indexOf(':');
				String key = colon < 0 ? "" : line.substring(0, colon);
				isDigest = key.regionMatches(true, key.length() - 7, "-Digest", 0, 7) || key.toLowerCase(Locale.ROOT).contains("-digest-");
				isFound |= isDigest;
				isWorthKeeping |= !isDigest && !isBlank && !key.equalsIgnoreCase("Name");
			}
			if (!isDigest || isBlank) section.append(line);
			if (isBlank) {
				if (isWorthKeeping) kept.append(section);
				section.setLength(0);
				isWorthKeeping = false;
				isDigest = false;
			}
		}
		if (isWorthKeeping) kept.append(section);
		return isFound ? kept.toString().getBytes(StandardCharsets.ISO_8859_1) : manifest;
	}
}
