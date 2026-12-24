package io.github.cmdralph.fabricatedfml.core.names;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names in the strings of a class, which its code looks classes and members up by. A string that is nothing but a name is
 * one: an SRG name, alone, before a method's descriptor or after its owner, or a class of the game's with dots or slashes.
 * In any other string, such as a descriptor or the parts that one is joined from, the classes of the game that stand in it
 * as {@code La/b/C;} are names, which the semicolon ends.
 *
 * <p>An SRG name that the game calls differently from class to class stays unless an owner or a descriptor says which it
 * is: with the name as it was, {@code ObfuscationReflectionHelper} can still look it up when the game runs.
 */
final class Texts {
	private static final Pattern DESCRIPTOR = Pattern.compile("\\((?:\\[*(?:[BCDFIJSZ]|L[^;()\\[]+;))*\\)\\[*(?:[BCDFIJSVZ]|L[^;()\\[]+;)");
	/** A member after its owner, with or without a descriptor. */
	private static final Pattern REFERENCE = Pattern.compile("(?:L[^;()\\s]+;|[\\w$./]*[./])[mf]_\\d+_(?:[(:].*)?");
	private static final Pattern SRG = Pattern.compile("(?<![\\w$])[mf]_\\d+_");
	private static final Pattern PATH = Pattern.compile("[\\w$/]++");
	/** Longer than any single name, and than descriptors get in practice. */
	private static final int MAX = 1024;
	/** Longer than the name of any class of the game. */
	private static final int MAX_CLASS = 512;

	private Texts() {
	}

	/**
	 * The string with the game's own names in place of those that it holds, or {@code text} itself.
	 *
	 * @param supertypes for a member that is written after its owner
	 */
	static String rename(String text, Names names, Names.Supertypes supertypes) {
		if (text.length() <= MAX) {
			String whole = single(text, names, supertypes);
			if (whole != null) return whole;
		}
		return classesIn(text, names);
	}

	/**
	 * What a renamed string still names by a name that the game doesn't have, or null: an SRG name, or a class that is written
	 * with slashes among other text.
	 */
	static String unrenamed(String text, Names names) {
		Matcher member = SRG.matcher(text);
		while (member.find()) {
			if (names.isMember(member.group())) return member.group();
		}
		Matcher path = PATH.matcher(text);
		while (path.find()) {
			String type = path.group();
			if (type.indexOf('/') >= 0 && !names.type(type).equals(type)) return type;
		}
		return null;
	}

	/** What a string that is one name says, or null where it is none. */
	private static String single(String text, Names names, Names.Supertypes supertypes) {
		if (names.isMember(text)) return names.hasSeveralNames(text) ? text : names.member(text);
		if (names.isGame(text)) return names.type(text);
		if (REFERENCE.matcher(text).matches()) return new Selectors(names, supertypes).rename(text, Selectors.Kind.EITHER, "", null);
		int paren = text.indexOf('(');
		if (paren > 0 && names.isMember(text.substring(0, paren))) {
			String descriptor = text.substring(paren);
			if (!DESCRIPTOR.matcher(descriptor).matches()) return null;
			Set<String> found = names.candidates(text.substring(0, paren), descriptor);
			return found.size() == 1 ? found.iterator().next() + names.descriptor(descriptor) : text;
		}
		if (text.indexOf('.') > 0 && text.indexOf('/') < 0) {
			String type = text.replace('.', '/');
			if (names.isGame(type)) return names.type(type).replace('/', '.');
		}
		return null;
	}

	private static String classesIn(String text, Names names) {
		StringBuilder renamed = new StringBuilder();
		int copied = 0;
		int end = -1;
		for (int at = text.indexOf('L'); at >= 0; at = text.indexOf('L', at + 1)) {
			// Looked for again only once it lies behind, so that many letters before one semicolon cost little.
			if (end < at) end = text.indexOf(';', at);
			if (end < 0) break;
			if (end - at > MAX_CLASS) continue;
			String type = text.substring(at + 1, end);
			if (!names.isGame(type)) continue;
			renamed.append(text, copied, at + 1).append(names.type(type));
			copied = end;
			at = end;
		}
		return copied == 0 ? text : renamed.append(text, copied, text.length()).toString();
	}
}
