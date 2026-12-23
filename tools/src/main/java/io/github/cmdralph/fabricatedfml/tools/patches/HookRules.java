package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the generator is told not to work out itself, one rule a line, {@code #} starts a comment:
 *
 * <pre>
 * game [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt;                        the method stays the game's
 * redirect [&lt;first&gt;-&lt;last&gt;] &lt;owner&gt;.&lt;name(args)ret&gt; &lt;class&gt;.&lt;name&gt;    calls the platform adds go to a static method
 * </pre>
 *
 * A range in square brackets compares the first two numbers of the version. A rule that applies to the version and finds
 * nothing is stale, and fails the build.
 */
public final class HookRules {
	private static final Pattern RANGE = Pattern.compile("\\[(\\d+\\.\\d+)(?:\\.\\d+)?-(\\d+\\.\\d+)(?:\\.\\d+)?]");

	/** The rules of this version, each with its line. */
	private final Map<String, String> game = new LinkedHashMap<>();
	private final Map<String, String> redirects = new LinkedHashMap<>();
	private final Set<String> used = ConcurrentHashMap.newKeySet();

	public static HookRules parse(String text, String minecraft) {
		HookRules rules = new HookRules();
		int version = version(minecraft);
		for (String line : text.split("\\R")) {
			String rule = line.replaceAll("(^|\\s)#.*", "").strip();
			if (rule.isEmpty()) continue;
			List<String> words = new ArrayList<>(List.of(rule.split("\\s+")));
			Matcher range = words.size() > 1 ? RANGE.matcher(words.get(1)) : null;
			if (range != null && words.get(1).startsWith("[")) {
				if (!range.matches()) throw new IllegalArgumentException("Not a version range: " + line);
				words.remove(1);
				if (version < version(range.group(1)) || version > version(range.group(2))) continue;
			}
			if (words.get(0).equals("game") && words.size() == 2 && words.get(1).indexOf('#') > 0 && words.get(1).indexOf('(') > 0) {
				rules.game.put(words.get(1), rule);
			} else if (words.get(0).equals("redirect") && words.size() == 3 && words.get(1).indexOf('.') > 0 && words.get(1).indexOf('(') > 0
					&& words.get(2).indexOf('.') > 0) {
				rules.redirects.put(words.get(1), words.get(2));
			} else {
				throw new IllegalArgumentException("Not a rule of the hooks: " + line);
			}
		}
		return rules;
	}

	/** The first two numbers of a version as one. */
	private static int version(String version) {
		String[] parts = version.split("\\.");
		if (parts.length < 2) throw new IllegalArgumentException("Not a version: " + version);
		return Integer.parseInt(parts[0]) * 1000 + Integer.parseInt(parts[1].replaceAll("\\D.*", ""));
	}

	/** Whether a method that would get a recipe stays the game's; {@code key} is {@code class#name(args)ret}. */
	public boolean game(String key) {
		if (!game.containsKey(key)) return false;
		used.add(key);
		return true;
	}

	/** The {@code class.name} of the static method that takes such a call, or null. */
	String redirect(String owner, String name, String desc) {
		String call = owner + "." + name + desc;
		String target = redirects.get(call);
		if (target != null) used.add(call);
		return target;
	}

	/** @throws IllegalStateException naming the rules of this version that found nothing */
	void checkUsed() {
		List<String> unused = new ArrayList<>();
		game.forEach((key, rule) -> {
			if (!used.contains(key)) unused.add(rule);
		});
		redirects.forEach((call, target) -> {
			if (!used.contains(call)) unused.add("redirect " + call + " " + target);
		});
		if (!unused.isEmpty()) throw new IllegalStateException("Rules of the hooks that find nothing: " + unused);
	}
}
