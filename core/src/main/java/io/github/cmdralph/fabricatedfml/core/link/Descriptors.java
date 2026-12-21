package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayList;
import java.util.List;

/**
 * The classes named in descriptors, which come from untrusted files: unlike ASM's {@code Type}, which can loop for ever on
 * a broken one, this reads each character once.
 */
final class Descriptors {
	private Descriptors() {
	}

	/** The internal names of the classes in a field or method descriptor, arrays by their element class. */
	static List<String> classes(String descriptor) {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < descriptor.length(); i++) {
			if (descriptor.charAt(i) != 'L') continue;
			int end = descriptor.indexOf(';', i + 1);
			if (end < 0) break;
			names.add(descriptor.substring(i + 1, end));
			i = end;
		}
		return names;
	}

	/** The class an internal name or array descriptor needs: itself, the element class, or {@code null} for primitives. */
	static String elementClass(String name) {
		if (!name.startsWith("[")) return name.isEmpty() ? null : name;
		int i = 0;
		while (i < name.length() && name.charAt(i) == '[') i++;
		return name.length() > i + 2 && name.charAt(i) == 'L' && name.endsWith(";") ? name.substring(i + 1, name.length() - 1) : null;
	}
}
