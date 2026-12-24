package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The {@code --name value} arguments a program may be given ahead of its others, for what only one platform's build says.
 *
 * @param named by name, without the dashes
 * @param rest  the other arguments
 */
record LeadingOptions(Map<String, String> named, String[] rest) {
	static LeadingOptions of(String[] args, Set<String> known) {
		Map<String, String> named = new HashMap<>();
		int next = 0;
		for (; next < args.length && args[next].startsWith("--"); next += 2) {
			String name = args[next].substring(2);
			if (!known.contains(name)) throw new IllegalArgumentException("Unknown option " + args[next] + "; known: " + known);
			if (next + 1 == args.length) throw new IllegalArgumentException("Option " + args[next] + " needs a value");
			if (named.put(name, args[next + 1]) != null) throw new IllegalArgumentException("Option " + args[next] + " is given twice");
		}
		return new LeadingOptions(named, Arrays.copyOfRange(args, next, args.length));
	}
}
