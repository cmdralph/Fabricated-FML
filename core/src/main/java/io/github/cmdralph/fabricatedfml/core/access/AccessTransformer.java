package io.github.cmdralph.fabricatedfml.core.access;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/**
 * An access transformer file's directives, and their translation into class tweaks.
 *
 * <p>A class tweaker can only open access, so what would narrow it (a lower visibility, an added {@code final}) is
 * dropped, and {@code protected} becomes {@code public}: whoever could use the member still can.
 */
public final class AccessTransformer {
	private static final Pattern LINE = Pattern.compile("(public|protected|default|private)([+-]f)?\\s+([^\\s]+)(?:\\s+([^\\s]+))?.*");
	private static final Pattern METHOD = Pattern.compile("([^(]+)(\\([^)]*\\)\\S+)");

	private record Directive(boolean opens, boolean unfinal, String owner, String member) {
	}

	/** The most of a line that a message quotes, and the most notes a mod gets. */
	private static final int QUOTED = 200;
	private static final int MAX_NOTES = 500;

	/** Each once: a wildcard is expanded for every time it is written. */
	private final Set<Directive> directives = new LinkedHashSet<>();

	public static AccessTransformer parse(String text) throws MetadataException {
		AccessTransformer transformer = new AccessTransformer();
		int number = 0;
		for (String raw : text.split("\\R", -1)) {
			number++;
			int comment = raw.indexOf('#');
			String line = (comment < 0 ? raw : raw.substring(0, comment)).trim();
			if (line.isEmpty()) continue;
			Matcher matcher = LINE.matcher(line);
			String member = matcher.matches() ? matcher.group(4) : null;
			if (!matcher.matches() || member != null && member.indexOf('(') >= 0 && !member.equals("*()") && !METHOD.matcher(member).matches()) {
				throw new MetadataException("line " + number + " of its access transformer can't be read: " + Lines.clean(line, QUOTED));
			}
			String owner = matcher.group(3).replace('.', '/');
			if (!isClassName(owner)) throw new MetadataException("line " + number + " of its access transformer names no class: " + Lines.clean(line, QUOTED));
			boolean opens = matcher.group(1).equals("public") || matcher.group(1).equals("protected");
			transformer.directives.add(new Directive(opens, "-f".equals(matcher.group(2)), owner, member));
		}
		return transformer;
	}

	/** A file system may take a name with an empty part for the one without it, and may refuse control characters. */
	private static boolean isClassName(String owner) {
		return !owner.startsWith("/") && !owner.endsWith("/") && !owner.contains("//") && owner.chars().noneMatch(Character::isISOControl);
	}

	/**
	 * Adds the directives to {@code tweaks}.
	 *
	 * @param game      the game's classes as they are without tweaks
	 * @param tweakable the classes Fabric Loader applies class tweakers to
	 * @param notes     gets a line for each directive that has no effect here
	 */
	public void convert(ClassIndex game, Predicate<String> tweakable, ClassTweaks tweaks, List<String> notes) {
		for (Directive directive : directives) {
			String owner = directive.owner();
			ClassIndex.ClassInfo info = tweakable.test(owner) ? game.get(owner) : null;
			if (info == null) {
				note(notes, (tweakable.test(owner) ? "the game has no class " : "not a class of the game: ") + owner.replace('/', '.'));
				continue;
			}
			if (directive.member() == null) {
				if (directive.opens()) tweaks.accessibleClass(owner);
				if (directive.unfinal()) tweaks.extendableClass(owner);
			} else if (directive.member().equals("*")) {
				info.fields().keySet().forEach(field -> field(directive, field, tweaks));
			} else if (directive.member().equals("*()")) {
				info.methods().forEach((method, access) -> method(directive, method, access, tweaks));
			} else {
				one(directive, info, tweaks, notes);
			}
		}
	}

	private static void one(Directive directive, ClassIndex.ClassInfo info, ClassTweaks tweaks, List<String> notes) {
		String member = directive.member();
		boolean found = false;
		if (member.indexOf('(') >= 0) {
			Integer access = info.methods().get(member);
			found = access != null;
			if (found) method(directive, member, access, tweaks);
		} else {
			for (Map.Entry<String, Integer> field : info.fields().entrySet()) {
				if (!field.getKey().startsWith(member + ":")) continue;
				field(directive, field.getKey(), tweaks);
				found = true;
			}
		}
		if (!found) note(notes, "the game has no " + directive.owner().replace('/', '.') + "." + member);
	}

	private static void note(List<String> notes, String what) {
		if (notes.size() < MAX_NOTES) notes.add("access transformer: " + Lines.clean(what, QUOTED));
	}

	private static void field(Directive directive, String field, ClassTweaks tweaks) {
		int colon = field.indexOf(':');
		if (directive.opens()) tweaks.accessibleField(directive.owner(), field.substring(0, colon), field.substring(colon + 1));
		if (directive.unfinal()) tweaks.mutableField(directive.owner(), field.substring(0, colon), field.substring(colon + 1));
	}

	private static void method(Directive directive, String method, int access, ClassTweaks tweaks) {
		int paren = method.indexOf('(');
		String name = method.substring(0, paren);
		String desc = method.substring(paren);
		if (name.equals("<clinit>")) return;
		if (directive.opens()) tweaks.accessibleMethod(directive.owner(), name, desc);
		// Fabric makes a private method it opens final; NeoForge leaves it for subclasses to override.
		boolean wasPrivate = (access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == Opcodes.ACC_PRIVATE;
		boolean overridable = directive.unfinal() || directive.opens() && wasPrivate && (access & Opcodes.ACC_FINAL) == 0;
		if (overridable && !name.equals("<init>")) tweaks.extendableMethod(directive.owner(), name, desc);
	}
}
