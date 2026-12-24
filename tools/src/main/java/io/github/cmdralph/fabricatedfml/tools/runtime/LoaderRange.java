package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Whether a Fabric mod accepts a Fabric Loader below 0.12.0, which has Mixin run its mixins by its old rules. A launch asks
 * Loader ({@code LoaderBridge.isOldMixin}); the build has none to ask, so this reads the {@code depends} and {@code breaks}
 * of the mod's {@code fabric.mod.json} as Loader reads version predicates. Loader's dependency overrides are a player's and
 * don't count here.
 */
final class LoaderRange {
	private static final Pattern NUMBER = Pattern.compile("[0-9]{1,9}");

	/**
	 * A semantic version, or with {@code after} the next one that could be told apart from it.
	 *
	 * @param pre the part after {@code -}, null where there is none
	 */
	private record Version(List<Integer> parts, String pre, boolean after) {
		int part(int at) {
			return at < parts.size() ? parts.get(at) : 0;
		}

		int compare(Version bound) {
			for (int i = 0; i < Math.max(parts.size(), bound.parts.size()); i++) {
				int order = Integer.compare(part(i), bound.part(i));
				if (order != 0) return order;
			}
			int order = pre == null || bound.pre == null ? Boolean.compare(pre == null, bound.pre == null) : comparePre(pre, bound.pre);
			return order != 0 ? order : Boolean.compare(after, bound.after);
		}
	}

	/** One part of a predicate; a null bound is one no Loader's version meets. */
	private record Term(String operator, Version bound) {
		boolean holds(Version version) {
			if (bound == null) return false;
			int order = version.compare(bound);
			return switch (operator) {
				case ">=" -> order >= 0;
				case "<=" -> order <= 0;
				case ">" -> order > 0;
				case "<" -> order < 0;
				case "~" -> order >= 0 && version.part(0) == bound.part(0) && version.part(1) == bound.part(1);
				case "^" -> order >= 0 && version.part(0) == bound.part(0);
				default -> order == 0;
			};
		}
	}

	/** Every version of Loader from here on has Mixin go by the current rules. */
	private static final Version CURRENT = new Version(List.of(0, 12, 0), "", false);

	/**
	 * Lower than any version, as an interval of Loader's without a lower bound is. To Loader there is room below {@code 0-},
	 * so that a mod which breaks {@code 0.x} still accepts some old one.
	 */
	private static final Version LOWEST = new Version(List.of(-1), null, false);

	private LoaderRange() {
	}

	/** @param metadata a mod's {@code fabric.mod.json} */
	static boolean takesOld(Map<String, Object> metadata) {
		List<List<List<Term>>> depends = predicates(metadata.get("depends"));
		List<List<List<Term>>> breaks = predicates(metadata.get("breaks"));
		// What a version meets changes only at a bound, so one at each and one right behind it stand for all.
		List<Version> versions = new ArrayList<>(List.of(LOWEST, CURRENT));
		for (List<List<Term>> entry : concat(depends, breaks)) {
			for (List<Term> predicate : entry) {
				for (Term term : predicate) {
					if (term.bound == null) continue;
					add(versions, term.bound);
					if (term.operator.equals("^")) add(versions, new Version(List.of(term.bound.part(0) + 1), "", false));
					if (term.operator.equals("~")) add(versions, new Version(List.of(term.bound.part(0), term.bound.part(1) + 1), "", false));
				}
			}
		}
		boolean takesAny = false;
		for (Version version : versions) {
			if (!depends.stream().allMatch(entry -> meets(entry, version)) || breaks.stream().anyMatch(entry -> meets(entry, version))) continue;
			if (version.compare(CURRENT) < 0) return true;
			takesAny = true;
		}
		// Loader takes a mod that accepts no version at all for an old one.
		return !takesAny;
	}

	private static void add(List<Version> versions, Version bound) {
		versions.add(bound);
		versions.add(new Version(bound.parts, bound.pre, true));
	}

	private static <T> List<T> concat(List<T> one, List<T> other) {
		List<T> both = new ArrayList<>(one);
		both.addAll(other);
		return both;
	}

	private static boolean meets(List<List<Term>> alternatives, Version version) {
		return alternatives.stream().anyMatch(terms -> terms.stream().allMatch(term -> term.holds(version)));
	}

	/** What a block says of Loader, by either name: for each, the alternatives, one of which is to be met. */
	private static List<List<List<Term>>> predicates(Object block) {
		List<List<List<Term>>> entries = new ArrayList<>();
		if (!(block instanceof Map<?, ?> map)) return entries;
		for (String name : List.of("fabricloader", "fabric-loader")) {
			Object value = map.get(name);
			if (value == null) continue;
			List<List<Term>> alternatives = new ArrayList<>();
			for (Object one : value instanceof List<?> list ? list : List.of(value)) alternatives.add(terms(String.valueOf(one)));
			entries.add(alternatives);
		}
		return entries;
	}

	/** The parts of a predicate, all of which are to be met. */
	private static List<Term> terms(String predicate) {
		List<Term> terms = new ArrayList<>();
		for (String part : predicate.split(" ")) {
			String rest = part.trim();
			if (rest.isEmpty() || rest.equals("*")) continue;
			String operator = "";
			for (String known : new String[] {">=", "<=", ">", "<", "=", "~", "^"}) {
				if (rest.startsWith(known)) {
					operator = known;
					rest = rest.substring(known.length());
					break;
				}
			}
			terms.addAll(term(operator, rest));
		}
		return terms;
	}

	private static List<Term> term(String operator, String version) {
		int plus = version.indexOf('+');
		String core = plus < 0 ? version : version.substring(0, plus);
		int dash = core.indexOf('-');
		String pre = dash < 0 ? null : core.substring(dash + 1);
		if (dash >= 0) core = core.substring(0, dash);
		List<Term> unmet = List.of(new Term(operator, null));
		List<Integer> parts = new ArrayList<>();
		boolean isWildcard = false;
		for (String part : core.split("\\.", -1)) {
			if (part.equals("x") || part.equals("X") || part.equals("*")) {
				isWildcard = true;
			} else if (isWildcard || !NUMBER.matcher(part).matches()) {
				return unmet;
			} else {
				parts.add(Integer.parseInt(part));
			}
		}
		if (!isWildcard) return List.of(new Term(operator, new Version(parts, pre, false)));
		if (parts.isEmpty() || pre != null || !operator.isEmpty() && !operator.equals("=")) return unmet;
		// Loader takes 1.x for ^1 and 1.2.x for ~1.2, their prereleases included, and a longer one for a range.
		Version from = new Version(parts, "", false);
		if (parts.size() <= 2) return List.of(new Term(parts.size() == 1 ? "^" : "~", from));
		List<Integer> next = new ArrayList<>(parts);
		next.set(next.size() - 1, next.get(next.size() - 1) + 1);
		return List.of(new Term(">=", from), new Term("<", new Version(next, "", false)));
	}

	private static int comparePre(String one, String other) {
		List<String> first = one.isEmpty() ? List.of() : Arrays.asList(one.split("\\."));
		List<String> second = other.isEmpty() ? List.of() : Arrays.asList(other.split("\\."));
		for (int i = 0; i < Math.min(first.size(), second.size()); i++) {
			String a = first.get(i);
			String b = second.get(i);
			boolean isNumber = a.matches("0|[1-9][0-9]*");
			int order;
			if (isNumber != b.matches("0|[1-9][0-9]*")) order = isNumber ? -1 : 1;
			else order = isNumber && a.length() != b.length() ? Integer.compare(a.length(), b.length()) : a.compareTo(b);
			if (order != 0) return order;
		}
		return Integer.compare(first.size(), second.size());
	}
}
