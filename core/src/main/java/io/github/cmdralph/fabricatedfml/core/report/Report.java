package io.github.cmdralph.fabricatedfml.core.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;

/**
 * The player's report, {@code logs/fabricated-fml-report.txt}: the result on the first line, then versions, one line per
 * mod and the warnings. Every text is cut to size and kept on its line, so a mod can't forge lines.
 */
public final class Report {
	public static final String PATH = "logs/fabricated-fml-report.txt";
	private static final int MAX_NAME = 200;
	private static final int MAX_REASON = 600;

	/** What verification found. The report writes {@code PASSED} as {@code LOADED}. */
	public enum Status {
		PASSED("LOADED"), UNPROVEN("UNPROVEN"), DISABLED("DISABLED");

		private final String tag;

		Status(String tag) {
			this.tag = tag;
		}
	}

	private record Line(String id, String file, String text, boolean loaded) {
	}

	private final List<String> header = new ArrayList<>();
	private final List<Line> mods = new ArrayList<>();
	private final List<String> warnings = new ArrayList<>();
	private int translated;
	private int cached;

	/** A line under the result, e.g. {@code header("Minecraft", "26.3")}. */
	public Report header(String name, String value) {
		header.add(clean(name, MAX_NAME) + ": " + clean(value, MAX_NAME));
		return this;
	}

	public Report translations(int translated, int fromCache) {
		this.translated = translated;
		this.cached = fromCache;
		return this;
	}

	public Report mod(Status status, String id, String version, String file, List<String> reasons) {
		StringBuilder text = new StringBuilder("[").append(status.tag).append("] ").append(clean(id, MAX_NAME)).append(' ')
				.append(clean(version, MAX_NAME)).append(" (").append(clean(file, MAX_NAME)).append(')');
		if (!reasons.isEmpty()) text.append(": ").append(clean(String.join("; ", reasons), MAX_REASON));
		mods.add(new Line(id, file, text.toString(), status != Status.DISABLED));
		return this;
	}

	public Report warning(String warning) {
		warnings.add("- " + clean(warning, MAX_REASON));
		return this;
	}

	public String render() {
		long loaded = mods.stream().filter(Line::loaded).count();
		StringBuilder out = new StringBuilder();
		out.append(loaded).append(loaded == 1 ? " mod" : " mods").append(" loaded, ").append(mods.size() - loaded).append(" disabled\n\n");
		header.forEach(line -> out.append(line).append('\n'));
		out.append("Translated: ").append(translated).append(", from the cache: ").append(cached).append('\n');
		if (!mods.isEmpty()) out.append("\nMods:\n");
		mods.stream().sorted(Comparator.comparing(Line::id).thenComparing(Line::file).thenComparing(Line::text))
				.forEach(line -> out.append(line.text()).append('\n'));
		if (!warnings.isEmpty()) out.append("\nWarnings:\n");
		warnings.forEach(line -> out.append(line).append('\n'));
		return out.toString();
	}

	/** Replaces {@link #PATH} under the game directory. */
	public void write(Path gameDir) throws IOException {
		Path file = gameDir.resolve(PATH);
		Path logs = file.toAbsolutePath().getParent();
		Files.createDirectories(logs);
		AtomicFiles.writeAtomically(file, render().getBytes(StandardCharsets.UTF_8), logs);
	}

	/** At most {@code max} characters, with spaces for whatever would break, hide or reorder a line. */
	private static String clean(String text, int max) {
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
