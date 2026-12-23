package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.Collection;
import java.util.Collections;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a source patch changes the patched source, by the line numbers the platform's classes keep: the lines it adds, and
 * where it takes lines out. Comments, blank lines and imports are no code and don't count.
 *
 * @param cut the line that stands where lines were taken out
 */
record PatchLines(NavigableSet<Integer> added, NavigableSet<Integer> cut) {
	static final PatchLines NONE = new PatchLines(Collections.emptyNavigableSet(), Collections.emptyNavigableSet());
	/** A hunk's header; the start in the patched file is left open and follows from the hunks before. */
	private static final Pattern HUNK = Pattern.compile("@@ -(\\d+)(?:,(\\d+))? \\+(?:_|\\d+)(?:,(\\d+))? @@.*");

	static PatchLines parse(String diff) {
		NavigableSet<Integer> added = new TreeSet<>();
		NavigableSet<Integer> cut = new TreeSet<>();
		int shift = 0;
		int line = 0;
		boolean inHunk = false;
		for (String text : diff.split("\\R")) {
			if (text.startsWith("@@")) {
				Matcher hunk = HUNK.matcher(text);
				if (!hunk.matches()) throw new IllegalArgumentException("Not a hunk of a patch: " + text);
				line = Integer.parseInt(hunk.group(1)) + shift;
				shift += length(hunk.group(3)) - length(hunk.group(2));
				inHunk = true;
			} else if (!inHunk || text.startsWith("\\")) {
				continue;
			} else if (text.startsWith("+")) {
				if (isCode(text.substring(1))) added.add(line);
				line++;
			} else if (text.startsWith("-")) {
				if (isCode(text.substring(1))) cut.add(line);
			} else {
				line++;
			}
		}
		return new PatchLines(added, cut);
	}

	private static int length(String count) {
		return count == null ? 1 : Integer.parseInt(count);
	}

	private static boolean isCode(String line) {
		String text = line.strip();
		return !text.isEmpty() && !text.startsWith("//") && !text.startsWith("/*") && !text.startsWith("* ") && !text.equals("*")
				&& !text.startsWith("*/") && !text.startsWith("import ");
	}

	/** Whether a method with code on these lines is touched: one of them is added, or lines went between them. */
	boolean touches(Collection<Integer> lines) {
		if (lines.isEmpty()) return false;
		if (lines.stream().anyMatch(added::contains)) return true;
		Integer first = cut.ceiling(Collections.min(lines));
		return first != null && first <= Collections.max(lines);
	}
}
