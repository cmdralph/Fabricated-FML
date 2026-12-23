package io.github.cmdralph.fabricatedfml.tools;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The {@code [<first>-<last>]} that a line of our rule files may name; it compares the first two numbers of a version. */
public final class VersionRange {
	private static final Pattern RANGE = Pattern.compile("\\[(\\d+\\.\\d+)(?:\\.\\d+)?-(\\d+\\.\\d+)(?:\\.\\d+)?]");

	private VersionRange() {
	}

	public static boolean is(String word) {
		return word.startsWith("[");
	}

	public static boolean covers(String word, String minecraft) {
		Matcher range = RANGE.matcher(word);
		if (!range.matches()) throw new IllegalArgumentException("Not a version range: " + word);
		int version = number(minecraft);
		return version >= number(range.group(1)) && version <= number(range.group(2));
	}

	private static int number(String version) {
		String[] parts = version.split("\\.");
		if (parts.length < 2) throw new IllegalArgumentException("Not a version: " + version);
		return Integer.parseInt(parts[0]) * 1000 + Integer.parseInt(parts[1].replaceAll("\\D.*", ""));
	}
}
