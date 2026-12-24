package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import io.github.cmdralph.fabricatedfml.tools.VersionRange;

/**
 * What the generator is told not to work out itself, one rule a line, {@code #} starts a comment:
 *
 * <pre>
 * game [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt;                        the method stays the game's
 * always [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt;                      the method's hook is there whatever the mods need
 * variable [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt; &lt;variable&gt;         the platform's method gets back a variable of the game's that is a
 *                                                                  copy of a parameter, for mixins that take it by its name
 * redirect [&lt;first&gt;-&lt;last&gt;] &lt;owner&gt;.&lt;name(args)ret&gt; &lt;class&gt;.&lt;name&gt;    calls the platform adds go to a static method
 * both [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt; &lt;owner&gt;.&lt;name(args)ret&gt; &lt;class&gt;.&lt;name&gt;
 *                                                                  the call the platform's method makes in the place of the game's,
 *                                                                  which has fewer arguments, is made after it, and a static method
 *                                                                  makes one result of the two
 * uncalled [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name(args)ret&gt;       the hooks may take the method's last call: what a mixin
 *                                                                  does there is done elsewhere, or can be done without
 * unfilled [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;init(args)V&gt; &lt;name:descriptor&gt;
 *                                                                  the game's constructor may leave the platform's field unset
 * </pre>
 *
 * A range in square brackets compares the first two numbers of the version. A rule that applies to the version and finds
 * nothing is stale, and fails the build.
 */
public final class HookRules {
	/** The rules of this version, each with its line. */
	private final Map<String, String> game = new LinkedHashMap<>();
	private final Map<String, String> redirects = new LinkedHashMap<>();
	private final Set<String> always = new TreeSet<>();
	/** The variables by method. */
	private final Map<String, String> variables = new LinkedHashMap<>();
	private final Map<String, Both> both = new LinkedHashMap<>();
	private final Set<String> uncalled = new TreeSet<>();
	/** The constructors with a field each, as {@code class#<init>(args)V name:descriptor}. */
	private final Set<String> unfilled = new TreeSet<>();
	private final Set<String> used = ConcurrentHashMap.newKeySet();

	/**
	 * @param call   the platform's, as {@code owner.name(args)ret}
	 * @param joiner the {@code class.name} of the static method that takes the game's result and the platform's
	 */
	record Both(String call, String joiner) {
	}

	public static HookRules parse(String text, String minecraft) {
		HookRules rules = new HookRules();
		for (String line : text.split("\\R")) {
			String rule = line.replaceAll("(^|\\s)#.*", "").strip();
			if (rule.isEmpty()) continue;
			List<String> words = new ArrayList<>(List.of(rule.split("\\s+")));
			if (words.size() > 1 && VersionRange.is(words.get(1)) && !VersionRange.covers(words.remove(1), minecraft)) continue;
			boolean isMethod = words.size() > 1 && words.get(1).indexOf('#') > 0 && words.get(1).indexOf('(') > 0;
			if (words.get(0).equals("game") && words.size() == 2 && isMethod) {
				rules.game.put(words.get(1), rule);
			} else if (words.get(0).equals("uncalled") && words.size() == 2 && isMethod) {
				rules.uncalled.add(words.get(1));
			} else if (words.get(0).equals("unfilled") && words.size() == 3 && isMethod && words.get(1).contains("#<init>(")
					&& words.get(2).indexOf(':') > 0) {
				rules.unfilled.add(words.get(1) + " " + words.get(2));
			} else if (words.get(0).equals("always") && words.size() == 2 && isMethod) {
				rules.always.add(words.get(1));
			} else if (words.get(0).equals("variable") && words.size() == 3 && isMethod) {
				if (rules.variables.put(words.get(1), words.get(2)) != null) throw new IllegalArgumentException("A second variable for a method: " + line);
			} else if (words.get(0).equals("redirect") && words.size() == 3 && words.get(1).indexOf('.') > 0 && words.get(1).indexOf('(') > 0
					&& words.get(2).indexOf('.') > 0) {
				rules.redirects.put(words.get(1), words.get(2));
			} else if (words.get(0).equals("both") && words.size() == 4 && isMethod && words.get(2).indexOf('.') > 0
					&& words.get(2).indexOf('(') > 0 && words.get(3).indexOf('.') > 0) {
				if (rules.both.put(words.get(1), new Both(words.get(2), words.get(3))) != null) throw new IllegalArgumentException("A second call for a method: " + line);
			} else {
				throw new IllegalArgumentException("Not a rule of the hooks: " + line);
			}
		}
		return rules;
	}

	/** Whether a method that would get a recipe stays the game's; {@code key} is {@code class#name(args)ret}. */
	public boolean game(String key) {
		if (!game.containsKey(key)) return false;
		used.add(key);
		return true;
	}

	/** The methods that may lose their last caller, as {@code class#name(args)ret}; the list of the uncalled ones checks them. */
	public Set<String> uncalled() {
		return uncalled;
	}

	/** The fields that a constructor may leave unset, as {@code class#<init>(args)V name:descriptor}; the list of those checks them. */
	public Set<String> unfilled() {
		return unfilled;
	}

	/** The methods whose hooks are always there, as {@code class#name(args)ret}; the build fails without one. */
	Set<String> always() {
		return always;
	}

	/** The variable a method gets back, or null; to be asked only by what gives it back. */
	String variable(String key) {
		if (variables.containsKey(key)) used.add("variable " + key);
		return variables.get(key);
	}

	/** The call a method makes beside the game's, or null; to be asked only by what has it do that. */
	Both both(String key) {
		if (both.containsKey(key)) used.add("both " + key);
		return both.get(key);
	}

	/** The {@code class.name} of the static method that takes such a call, or null. */
	public String redirect(String owner, String name, String desc) {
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
		variables.forEach((key, name) -> {
			if (!used.contains("variable " + key)) unused.add("variable " + key + " " + name);
		});
		both.forEach((key, one) -> {
			if (!used.contains("both " + key)) unused.add("both " + key + " " + one.call() + " " + one.joiner());
		});
		redirects.forEach((call, target) -> {
			if (!used.contains(call)) unused.add("redirect " + call + " " + target);
		});
		if (!unused.isEmpty()) throw new IllegalStateException("Rules of the hooks that find nothing: " + unused);
	}
}
