package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.List;

/** The pieces of a class's generic signature, so that one of its supertypes can be taken from another's. */
final class ClassSignature {
	private ClassSignature() {
	}

	/** The type parameters, or nothing, and then each supertype. */
	static List<String> parts(String signature) {
		List<String> parts = new ArrayList<>();
		if (!signature.startsWith("<")) parts.add("");
		int depth = 0;
		int start = 0;
		for (int i = 0; i < signature.length(); i++) {
			char next = signature.charAt(i);
			if (next == '<') depth++;
			else if (next == '>') depth--;
			// The type parameters end where their bracket closes, a supertype at its semicolon.
			if (depth == 0 && (next == '>' && start == 0 && signature.startsWith("<") || next == ';')) {
				parts.add(signature.substring(start, i + 1));
				start = i + 1;
			}
		}
		return parts;
	}

	/** The supertype among {@link #parts} that is of this class, or null. */
	static String of(List<String> parts, String name) {
		return parts.stream().skip(1).filter(part -> name.equals(raw(part))).findFirst().orElse(null);
	}

	/** The internal name of a supertype, a nested one of a generic class being written with a dot. */
	private static String raw(String type) {
		StringBuilder name = new StringBuilder();
		int depth = 0;
		for (int i = 1; i < type.length() - 1; i++) {
			char next = type.charAt(i);
			if (next == '<') depth++;
			else if (next == '>') depth--;
			else if (depth == 0) name.append(next == '.' ? '$' : next);
		}
		return name.toString();
	}
}
