package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.Fence;

/**
 * Renames what a mixin writes to name classes and members: {@code name}, {@code name(desc)ret}, {@code Lowner;name(desc)},
 * {@code owner.name}, {@code name:desc}, a class alone, any of these with a quantifier, and chains of them. Only the names
 * change; spaces, quantifiers and the way a class is written stay. Regular expressions and {@code @} selectors, which are
 * no names, stay as they are.
 */
final class Selectors {
	/** What a selector names, where its form doesn't say. */
	enum Kind {
		METHOD,
		FIELD,
		EITHER
	}

	/** Longer than any selector: refmaps reach 493 characters. */
	static final int MAX_LENGTH = 8192;
	/** A method named without an owner, a quantifier or a further step: its name, and perhaps its descriptor. */
	private static final Pattern NAME = Pattern.compile("[^.;:/*+{}()@<>\\[\\]-]++");
	private static final Pattern UNOWNED = Pattern.compile("([^.;:/*+{}()@<>\\[\\]-]++)(\\([^()*+{}>]*+\\)[^()*+{}>-]*+)?");

	private record Change(int from, int to, String text) {
	}

	/**
	 * A selector without its spaces, which Mixin takes no notice of, and where each of its characters was.
	 *
	 * @param at for each character of {@code text}, its index in the selector as written
	 */
	private record Packed(String text, int[] at) {
		static Packed of(String written) {
			StringBuilder text = new StringBuilder(written.length());
			int[] at = new int[written.length()];
			for (int i = 0; i < written.length(); i++) {
				if (Character.isWhitespace(written.charAt(i))) continue;
				at[text.length()] = i;
				text.append(written.charAt(i));
			}
			return new Packed(text.toString(), at);
		}
	}

	/** What is being renamed, and for whom. */
	private record Part(String text, Kind kind, String self, String descriptor, List<Change> changes) {
		/** Notes that the characters from {@code from} to {@code to} now read {@code renamed}, if they didn't before. */
		void change(int from, int to, String renamed) {
			if (from < to && !text.substring(from, to).equals(renamed)) changes.add(new Change(from, to, renamed));
		}
	}

	private final Names names;
	private final Names.Supertypes supertypes;

	Selectors(Names names, Names.Supertypes supertypes) {
		this.names = names;
		this.supertypes = supertypes;
	}

	/** A class written as {@code a.b.C}, {@code a/b/C} or {@code La/b/C;}, the same way with its new name. */
	String className(String written) {
		boolean isDescriptor = written.startsWith("L") && written.endsWith(";");
		String name = isDescriptor ? written.substring(1, written.length() - 1) : written;
		String type = name.replace('.', '/');
		if (!names.isGame(type)) return written;
		String renamed = written(name, names.type(type));
		return isDescriptor ? "L" + renamed + ";" : renamed;
	}

	/**
	 * The selector with the game's names.
	 *
	 * @param self       the class whose supertypes hold a member that is written without an owner: the mixin
	 * @param descriptor that of a method that the selector doesn't give one for, or null where nothing does
	 */
	String rename(String selector, Kind kind, String self, String descriptor) {
		if (selector.length() > MAX_LENGTH) return selector;
		String trimmed = selector.strip();
		if (trimmed.startsWith("@") || trimmed.endsWith("/")) return selector;
		Packed packed = Packed.of(selector);
		String text = packed.text();
		Part part = new Part(text, kind, self, descriptor, new ArrayList<>());
		for (int from = 0; from <= text.length();) {
			int arrow = text.indexOf("->", from);
			int to = arrow < 0 ? text.length() : arrow;
			int start = from;
			// After an arrow, how often the step before may be taken.
			if (from > 0 && start < to && text.charAt(start) == '{') {
				int close = text.indexOf('}', start);
				if (close >= 0 && close < to) start = close + 1;
			} else if (from > 0 && start < to && (text.charAt(start) == '*' || text.charAt(start) == '+')) {
				start++;
			}
			one(part, start, to);
			from = to + 2;
		}
		if (part.changes().isEmpty()) return selector;
		part.changes().sort(Comparator.comparingInt(Change::from).reversed());
		StringBuilder renamed = new StringBuilder(selector);
		for (Change change : part.changes()) renamed.replace(packed.at()[change.from()], packed.at()[change.to() - 1] + 1, change.text());
		return renamed.toString();
	}

	/** The name of the member that a selector without an owner starts with; empty for one that doesn't start so. */
	static String bareName(String selector) {
		if (selector.length() > MAX_LENGTH) return "";
		Matcher name = NAME.matcher(Packed.of(selector).text());
		return name.lookingAt() ? name.group() : "";
	}

	/**
	 * A selector for each name under which the targets of a mixin declare the method that {@code selector} stands for, with
	 * the descriptor, so that each matches in its own target only. Empty where one rename does for all, and where the
	 * selector's form holds one name only.
	 */
	List<String> forEach(String selector, List<String> targets) {
		if (targets.size() < 2 || selector.length() > MAX_LENGTH) return List.of();
		Matcher parts = UNOWNED.matcher(Packed.of(selector).text());
		if (!parts.matches()) return List.of();
		String name = parts.group(1);
		String desc = parts.group(2) == null ? "" : parts.group(2).replace('.', '/');
		Map<String, String> found = new LinkedHashMap<>();
		for (String target : targets) {
			Fence.check();
			Names.Overload declared = names.declared(target, name, desc, supertypes);
			if (declared != null) found.putIfAbsent(declared.target(), declared.target() + names.descriptor(declared.descriptor()));
		}
		return found.size() < 2 ? List.of() : List.copyOf(found.values());
	}

	/** One class or member, between {@code start} and {@code end}: owner, name, quantifier and descriptor, each optional. */
	private void one(Part part, int start, int end) {
		String text = part.text().substring(start, end);
		int paren = text.indexOf('(');
		int colon = paren < 0 ? text.indexOf(':') : -1;
		int headEnd = paren >= 0 ? paren : colon >= 0 ? colon : text.length();
		String head = text.substring(0, headEnd);
		String type = paren < 0 && colon < 0 ? className(head) : head;
		if (!type.equals(head)) {
			part.change(start, start + headEnd, type);
			return;
		}
		String desc = headEnd == text.length() ? null : text.substring(paren >= 0 ? paren : colon + 1);
		if (desc != null) classes(part, end - desc.length(), end);

		int ownerFrom = 0;
		int ownerTo = head.lastIndexOf('.');
		int nameFrom = ownerTo + 1;
		if (ownerTo < 0 && head.startsWith("L") && head.indexOf(';') >= 0) {
			ownerFrom = 1;
			ownerTo = head.indexOf(';');
			nameFrom = ownerTo + 1;
		}
		int nameTo = head.length();
		if (head.endsWith("*") || head.endsWith("+")) nameTo--;
		else if (head.endsWith("}") && head.indexOf('{', nameFrom) >= 0) nameTo = head.indexOf('{', nameFrom);
		nameTo = Math.max(nameFrom, nameTo);
		if (ownerTo < 0 && head.substring(nameFrom, nameTo).indexOf('/') >= 0) {
			ownerFrom = nameFrom;
			ownerTo = nameTo;
			nameFrom = nameTo;
		}

		String owner = null;
		if (ownerTo >= 0) {
			String written = head.substring(ownerFrom, ownerTo);
			owner = written.replace('.', '/');
			// An array's methods are written with its type as their owner.
			if (owner.startsWith("[")) classes(part, start + ownerFrom, start + ownerTo);
			else if (names.isGame(owner)) part.change(start + ownerFrom, start + ownerTo, written(written, names.type(owner)));
		}
		String name = head.substring(nameFrom, nameTo);
		// Constructors keep their names.
		if (name.isEmpty() || name.startsWith("<")) return;
		part.change(start + nameFrom, start + nameTo, member(part, owner == null ? part.self() : owner, name, desc));
	}

	private String member(Part part, String owner, String name, String desc) {
		if (desc != null && desc.startsWith("(")) {
			// The table says descriptors with slashes.
			String slashed = desc.replace('.', '/');
			return slashed.endsWith(")") ? names.methodStarting(owner, name, slashed, supertypes) : names.method(owner, name, slashed, supertypes);
		}
		if (desc != null || part.kind() == Kind.FIELD) return names.field(owner, name, supertypes);
		// An SRG name says itself which it is; another one may be a field's or a method's.
		if (part.kind() == Kind.EITHER && !names.isMember(name)) {
			String field = names.field(owner, name, supertypes);
			if (!field.equals(name)) return field;
		}
		if (part.descriptor() != null) return names.method(owner, name, part.descriptor(), supertypes);
		return names.methodStarting(owner, name, "", supertypes);
	}

	/** Renames the classes of a descriptor between {@code from} and {@code to}, each on its own. */
	private void classes(Part part, int from, int to) {
		for (int at = from; at < to; at++) {
			if (part.text().charAt(at) != 'L') continue;
			int end = part.text().indexOf(';', at);
			if (end < 0 || end >= to) return;
			String written = part.text().substring(at + 1, end);
			String type = written.replace('.', '/');
			if (names.isGame(type)) part.change(at + 1, end, written(written, names.type(type)));
			at = end;
		}
	}

	/** A class's new name, with dots where the old one was written with them. */
	private static String written(String before, String renamed) {
		return before.indexOf('.') < 0 ? renamed : renamed.replace('/', '.');
	}
}
