package io.github.cmdralph.fabricatedfml.core;

/** Text that a mod or a file had a hand in, made fit to show: on one line, and not without end. */
public final class Lines {
	private Lines() {
	}

	/** At most {@code max} characters, with spaces for whatever would break, hide or reorder a line. */
	public static String clean(String text, int max) {
		StringBuilder out = new StringBuilder(Math.min(text.length(), max) + 3);
		int i = 0;
		while (i < text.length() && out.length() < max) {
			int c = text.codePointAt(i);
			i += Character.charCount(c);
			int type = Character.getType(c);
			boolean unsafe = Character.isISOControl(c) || type == Character.FORMAT || type == Character.SURROGATE
					|| type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
			out.appendCodePoint(unsafe ? ' ' : c);
		}
		if (i < text.length()) out.append("...");
		return out.toString();
	}
}
