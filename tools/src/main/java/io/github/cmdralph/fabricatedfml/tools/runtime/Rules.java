package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What {@link RuntimeJar} leaves out and redirects. One rule a line, {@code #} starts a comment:
 *
 * <pre>
 * drop &lt;path&gt;               a file, or everything under a folder when it ends in /
 * keep &lt;path&gt;               a file a drop rule would have taken
 * redirect &lt;owner&gt;.&lt;name&gt;&lt;desc&gt; &lt;owner&gt;.&lt;name&gt;
 *                           calls go to this static method, which gets the receiver as its first argument
 * </pre>
 */
final class Rules {
	private final Set<String> drops = new HashSet<>();
	private final Set<String> keeps = new HashSet<>();
	private final Map<String, String> redirects = new HashMap<>();
	private final Set<String> unused = new TreeSet<>();

	static Rules parse(List<String> lines) {
		Rules rules = new Rules();
		for (String raw : lines) {
			String line = raw.replaceAll("#.*", "").trim();
			if (line.isEmpty()) continue;
			String[] words = line.split("\\s+");
			switch (words[0]) {
				case "drop" -> rules.drops.add(words[1]);
				case "keep" -> rules.keeps.add(words[1]);
				case "redirect" -> rules.redirects.put(words[1], words[2]);
				default -> throw new IllegalArgumentException("Not a rule: " + raw);
			}
			rules.unused.add(words[1]);
		}
		return rules;
	}

	boolean drops(String path) {
		if (used(keeps, path)) return false;
		if (used(drops, path)) return true;
		for (int slash = path.lastIndexOf('/'); slash >= 0; slash = path.lastIndexOf('/', slash - 1)) {
			if (used(drops, path.substring(0, slash + 1))) return true;
		}
		return false;
	}

	private boolean used(Set<String> rules, String key) {
		if (!rules.contains(key)) return false;
		unused.remove(key);
		return true;
	}

	/** The {@code owner.name} a call goes to, or null. */
	String redirect(String owner, String name, String desc) {
		String key = owner + "." + name + desc;
		String redirect = redirects.get(key);
		if (redirect != null) unused.remove(key);
		return redirect;
	}

	/** A rule that matches nothing means the platform changed and the rule needs another look. */
	void requireAllUsed() {
		if (!unused.isEmpty()) throw new IllegalStateException("These rules match nothing in the platform's jars: " + unused);
	}
}
