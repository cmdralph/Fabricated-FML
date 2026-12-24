package io.github.cmdralph.fabricatedfml.core.names;

import java.util.regex.Pattern;

/**
 * Names in the strings of a class, which its code looks classes and members up by. Only a string that is nothing but a name is
 * one: an SRG name, alone or before a method's descriptor, a class of the game's with dots or slashes, or a descriptor.
 */
final class Texts {
	private static final Pattern DESCRIPTOR = Pattern.compile("\\[*L[^;()\\[]+;|\\((?:\\[*(?:[BCDFIJSZ]|L[^;()\\[]+;))*\\)\\[*(?:[BCDFIJSVZ]|L[^;()\\[]+;)");
	/** Longer than any name of a class, and than descriptors get in practice. */
	private static final int MAX = 1024;

	private Texts() {
	}

	/** The string with the game's own name in place of the one it is, or {@code text} itself. */
	static String rename(String text, Names names) {
		if (text.length() > MAX || text.isEmpty()) return text;
		if (names.isMember(text)) return names.member(text);
		if (names.isGame(text)) return names.type(text);
		int paren = text.indexOf('(');
		if (paren > 0 && names.isMember(text.substring(0, paren))) {
			String descriptor = text.substring(paren);
			return DESCRIPTOR.matcher(descriptor).matches() ? names.member(text.substring(0, paren)) + names.descriptor(descriptor) : text;
		}
		if (text.indexOf('.') > 0 && text.indexOf('/') < 0) {
			String type = text.replace('.', '/');
			return names.isGame(type) ? names.type(type).replace('/', '.') : text;
		}
		return text.indexOf(';') > 0 && DESCRIPTOR.matcher(text).matches() ? names.descriptor(text) : text;
	}
}
