package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;

/** Reading a {@code mods.toml} of either platform: the text is untrusted, and so is the type of every value in it. */
final class TomlEntries {
	/** No real file comes near this; the parser is recursive and reads untrusted text. */
	static final int MAX_LENGTH = 1 << 20;
	private static final int MAX_NESTING = 64;
	/** No real mod lists more than a few dozen; each is read and checked. */
	static final int MAX_LISTED = 256;

	/** What one dialect makes of the parsed file. */
	interface Reading {
		ModFile read(UnmodifiableConfig file) throws MetadataException;
	}

	private TomlEntries() {
	}

	static ModFile read(String text, Reading reading) throws MetadataException {
		if (text.length() > MAX_LENGTH) throw new MetadataException("its mods.toml is larger than 1 MiB");
		if (nesting(text) > MAX_NESTING) throw new MetadataException("its mods.toml nests values too deeply");
		try {
			return reading.read(new TomlParser().parse(text));
		} catch (RuntimeException | StackOverflowError e) {
			throw new MetadataException("its mods.toml can't be read: " + e.getMessage(), e);
		}
	}

	/** The tables under a key: a list of them, or one that stands alone. */
	static List<UnmodifiableConfig> tables(UnmodifiableConfig config, String key) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value == null) return List.of();
		List<UnmodifiableConfig> tables = new ArrayList<>();
		for (Object one : value instanceof List<?> list ? list : List.of(value)) {
			if (!(one instanceof UnmodifiableConfig table)) throw new MetadataException("'" + key + "' in its mods.toml is no table");
			tables.add(table);
		}
		return tables;
	}

	static List<UnmodifiableConfig> listed(UnmodifiableConfig file, String key) throws MetadataException {
		List<UnmodifiableConfig> tables = tables(file, key);
		if (tables.size() > MAX_LISTED) throw new MetadataException("its mods.toml lists more than " + MAX_LISTED + " " + key);
		return tables;
	}

	static String required(UnmodifiableConfig entry, String key, String what) throws MetadataException {
		String value = string(entry, key);
		if (value == null || value.isEmpty()) throw new MetadataException(what + " in its mods.toml has no " + key);
		return value;
	}

	static String string(UnmodifiableConfig config, String key) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value == null || value instanceof String) return (String) value;
		throw new MetadataException("'" + key + "' in its mods.toml is no text");
	}

	/**
	 * A value that both platforms only show in their list of mods and so take of any type, as text, or null where there is
	 * none. A list is shown with commas.
	 */
	static String shown(UnmodifiableConfig config, String key) {
		Object value = config.get(List.of(key));
		if (value == null) return null;
		return value instanceof List<?> list ? list.stream().map(String::valueOf).collect(Collectors.joining(", ")) : value.toString();
	}

	/** A path as both platforms look it up in a jar: with slashes, and without the parts that are empty. */
	static String path(String written) {
		return Arrays.stream(written.replace('\\', '/').split("/")).filter(part -> !part.isEmpty()).collect(Collectors.joining("/"));
	}

	static String orElse(String value, String other) {
		return value == null ? other : value;
	}

	static <E extends Enum<E>> E constant(Class<E> type, String name, String written, String what) throws MetadataException {
		try {
			return Enum.valueOf(type, name);
		} catch (IllegalArgumentException e) {
			throw new MetadataException("'" + written + "' is no " + what, e);
		}
	}

	/** How deep arrays and inline tables nest. Brackets in comments and strings are text, as in the range {@code [1,)}. */
	private static int nesting(String text) {
		int depth = 0;
		int deepest = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '[' || c == '{') deepest = Math.max(deepest, ++depth);
			else if (c == ']' || c == '}') depth = Math.max(0, depth - 1);
			else if (c == '"' || c == '\'') i = stringEnd(text, i);
			else if (c == '#') {
				while (i + 1 < text.length() && text.charAt(i + 1) != '\n') i++;
			}
		}
		return deepest;
	}

	/** Where the string that starts at {@code start} ends: at its quote, or for one on a single line at the line's end. */
	private static int stringEnd(String text, int start) {
		char quote = text.charAt(start);
		String triple = String.valueOf(quote).repeat(3);
		boolean lines = text.startsWith(triple, start);
		int i = start + (lines ? 3 : 1);
		for (; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\' && quote == '"') i++;
			else if (lines ? text.startsWith(triple, i) : c == quote || c == '\n') break;
		}
		return lines ? i + 2 : i;
	}
}
