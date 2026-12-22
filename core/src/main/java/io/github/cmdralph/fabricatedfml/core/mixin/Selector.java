package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A member reference as injectors write one: an owner, a name and a descriptor, each optional, and a quantifier; or
 * regular expressions for them.
 */
final class Selector {
	private static final int MAX_LENGTH = 1_000;
	/** Characters a regular expression may look at, which bounds one that backtracks without end. */
	private static final int REGEX_STEPS = 100_000;
	private static final Pattern REGEX_PART = Pattern.compile("((owner|name|desc)\\s*=\\s*)?/(.*?)(?<!\\\\)/");
	private static final Pattern REGEX_START = Pattern.compile("^((owner|name|desc)=)?/.*");
	private static final Pattern COUNTS = Pattern.compile("\\{(\\d{0,6})(,?)(\\d{0,6})}");

	private final String owner;
	private final String name;
	private final String desc;
	private final Pattern[] patterns;
	private final int min;
	private final int max;

	private Selector(String owner, String name, String desc, Pattern[] patterns, int min, int max) {
		this.owner = owner;
		this.name = name;
		this.desc = desc;
		this.patterns = patterns;
		this.min = min;
		this.max = max;
	}

	/** Internal name of the owner, or {@code null}. */
	String owner() {
		return owner;
	}

	String name() {
		return name;
	}

	/** A method descriptor, a field's, or {@code null}. */
	String desc() {
		return desc;
	}

	/** The fewest members it must match. */
	int min() {
		return min;
	}

	/** The most members it takes, the first ones. */
	int max() {
		return max;
	}

	/**
	 * @param every whether a selector without a quantifier takes every match (as in {@code @At}) or the first one (as in
	 *              {@code method})
	 * @param budget pays for reading it
	 * @return the selector, or {@code null} where it can't be judged: {@code @Desc} and other dynamic ones, nested ones
	 *         ({@code ->}) and ones that don't parse
	 */
	static Selector parse(String text, boolean every, Budget budget) {
		// An annotation may name one again and again, and a pattern takes long to compile.
		budget.spend(1L + text.length());
		if (text.length() > MAX_LENGTH) return null;
		String rest = text.replaceAll("\\s", "");
		if (rest.startsWith("@")) return null;
		if (REGEX_START.matcher(rest).matches()) return regex(text);
		if (rest.contains("->")) return null;
		String owner = null;
		int dot = rest.lastIndexOf('.');
		if (dot >= 0) {
			owner = rest.substring(0, dot).replace('.', '/');
			rest = rest.substring(dot + 1);
		}
		int semicolon = rest.indexOf(';');
		// A name that starts with L, with a type in its descriptor, is not an owner.
		if (semicolon > 0 && rest.startsWith("L") && rest.substring(0, semicolon).indexOf('(') < 0
				&& rest.substring(0, semicolon).indexOf(':') < 0) {
			owner = rest.substring(1, semicolon);
			rest = rest.substring(semicolon + 1);
		}
		String desc = null;
		int paren = rest.indexOf('(');
		int colon = rest.indexOf(':');
		if (paren >= 0) {
			desc = rest.substring(paren);
			rest = rest.substring(0, paren);
		} else if (colon >= 0) {
			desc = rest.substring(colon + 1);
			rest = rest.substring(0, colon);
		}
		int min = 0;
		int max = every ? Integer.MAX_VALUE : 1;
		if (rest.endsWith("*")) {
			rest = rest.substring(0, rest.length() - 1);
			max = Integer.MAX_VALUE;
		} else if (rest.endsWith("+")) {
			rest = rest.substring(0, rest.length() - 1);
			min = 1;
			max = Integer.MAX_VALUE;
		} else if (rest.endsWith("}")) {
			int brace = rest.indexOf('{');
			Matcher counts = brace < 0 ? null : COUNTS.matcher(rest.substring(brace));
			if (counts == null || !counts.matches()) return null;
			rest = rest.substring(0, brace);
			min = count(counts.group(1), 0);
			max = counts.group(2).isEmpty() ? count(counts.group(1), Integer.MAX_VALUE) : count(counts.group(3), Integer.MAX_VALUE);
		}
		if (owner == null && rest.indexOf('/') >= 0) {
			owner = rest;
			rest = "";
		}
		return new Selector(owner, rest.isEmpty() ? null : rest, desc, null, min, max);
	}

	private static int count(String digits, int fallback) {
		return digits.isEmpty() ? fallback : Integer.parseInt(digits);
	}

	private static Selector regex(String text) {
		Pattern[] patterns = new Pattern[3];
		Matcher part = REGEX_PART.matcher(text);
		try {
			while (part.find()) {
				String key = part.group(2);
				int index = "owner".equals(key) ? 0 : "desc".equals(key) ? 2 : 1;
				if (patterns[index] != null) return null;
				patterns[index] = Pattern.compile(part.group(3));
			}
		} catch (PatternSyntaxException | StackOverflowError e) {
			return null;
		}
		return new Selector(null, null, null, patterns, 0, Integer.MAX_VALUE);
	}

	/**
	 * Whether it names the member.
	 *
	 * @param budget what running a regular expression is charged to
	 * @throws Budget.Exhausted where a regular expression can't be run in reasonable time
	 */
	boolean matches(String memberOwner, String memberName, String memberDesc, Budget budget) {
		if (patterns != null) {
			return find(patterns[0], memberOwner, budget) && find(patterns[1], memberName, budget)
					&& find(patterns[2], memberDesc, budget);
		}
		if (owner != null && !owner.equals(memberOwner)) return false;
		if (name != null && !name.equals(memberName)) return false;
		// A descriptor ending at the parameters matches any return type.
		return desc == null || desc.equals(memberDesc) || desc.endsWith(")") && memberDesc.startsWith(desc);
	}

	private static boolean find(Pattern pattern, String text, Budget budget) {
		return pattern == null || pattern.matcher(new Counted(text, new int[] {REGEX_STEPS}, budget)).find();
	}

	/** Text that gives up after it has been read too often. */
	private record Counted(String text, int[] left, Budget budget) implements CharSequence {
		@Override
		public char charAt(int index) {
			if (--left[0] < 0) throw new Budget.Exhausted();
			budget.spend(1);
			return text.charAt(index);
		}

		@Override
		public int length() {
			return text.length();
		}

		@Override
		public CharSequence subSequence(int start, int end) {
			return new Counted(text.substring(start, end), left, budget);
		}

		@Override
		public String toString() {
			return text;
		}
	}
}
