package io.github.cmdralph.fabricatedfml.core.names;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the game's names into an access transformer file. Only the names change: comments, spacing and line ends stay, and
 * so does a line that names nothing of the game, as stale ones do, or that can't be read, which its reader reports.
 */
final class AccessTransformerNames {
	/** The access, the class and the member, up to a comment. */
	private static final Pattern LINE = Pattern.compile("\\s*(?:public|protected|default|private)(?:[+-]f)?\\s+([^\\s#]+)(?:\\s+([^\\s#]+))?");
	private static final Pattern LINES = Pattern.compile("(?<=\n)|(?<=\r)(?!\n)");

	private AccessTransformerNames() {
	}

	static String rename(String text, Names names, Names.Supertypes supertypes) {
		StringBuilder renamed = new StringBuilder(text.length());
		for (String line : LINES.split(text)) {
			Matcher parts = LINE.matcher(line);
			if (!parts.lookingAt()) {
				renamed.append(line);
				continue;
			}
			String written = parts.group(1);
			String owner = written.replace('.', '/');
			String type = names.type(owner);
			renamed.append(line, 0, parts.start(1));
			renamed.append(type.equals(owner) ? written : written.indexOf('.') < 0 ? type : type.replace('/', '.'));
			int end = parts.end(1);
			if (parts.group(2) != null) {
				renamed.append(line, end, parts.start(2)).append(member(owner, parts.group(2), names, supertypes));
				end = parts.end(2);
			}
			renamed.append(line, end, line.length());
		}
		return renamed.toString();
	}

	/** A field's name, or a method's with its descriptor; wildcards are neither. */
	private static String member(String owner, String member, Names names, Names.Supertypes supertypes) {
		if (member.startsWith("*")) return member;
		int paren = member.indexOf('(');
		if (paren < 0) return names.field(owner, member, supertypes);
		String name = member.substring(0, paren);
		String desc = member.substring(paren);
		try {
			return names.method(owner, name, desc, supertypes) + names.descriptor(desc);
		} catch (IllegalArgumentException e) {
			return member;
		}
	}
}
