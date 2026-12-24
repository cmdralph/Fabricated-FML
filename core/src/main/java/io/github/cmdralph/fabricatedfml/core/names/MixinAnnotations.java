package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.names.ClassRenamer.Kept;
import io.github.cmdralph.fabricatedfml.core.names.Selectors.Kind;

/**
 * Puts the game's names into the strings of a mixin class's annotations, those of Mixin and MixinExtras. A string that the
 * class's refmap has stays, since it is the key: the refmap's value is what gets renamed. Every string of these
 * annotations is left {@link Kept}, so that {@link ClassRenamer} doesn't take one for a name on its own.
 */
final class MixinAnnotations {
	private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";
	/** How Mixin reads the target of an accessor or invoker off its method's name. */
	private static final Pattern GENERATED = Pattern.compile("(get|is|set|call|invoke|new|create)([A-Z])(.*?)(_\\$md.*)?");

	/** The annotated method or field; a class has neither name nor descriptor. */
	private record Member(String name, String desc) {
		static final Member NONE = new Member("", "");
	}

	private final Names names;
	private final Names.Supertypes supertypes;
	private final Selectors selectors;
	private final String self;
	private final Map<String, String> references;

	private MixinAnnotations(Names names, Names.Supertypes supertypes, String self, Map<String, String> references) {
		this.names = names;
		this.supertypes = supertypes;
		this.selectors = new Selectors(names, supertypes);
		this.self = self;
		this.references = references;
	}

	/**
	 * Changes the annotations of a mixin class, which still has the names that its jar uses.
	 *
	 * @param supertypes has the mixin's targets above the mixin
	 * @param references the class's refmap
	 */
	static void rename(ClassNode node, Names names, Names.Supertypes supertypes, Map<String, String> references) {
		MixinAnnotations annotations = new MixinAnnotations(names, supertypes, node.name, references);
		annotations.all(Member.NONE, node.visibleAnnotations, node.invisibleAnnotations);
		for (FieldNode field : node.fields) {
			annotations.all(new Member(field.name, field.desc), field.visibleAnnotations, field.invisibleAnnotations);
		}
		for (MethodNode method : node.methods) {
			Member member = new Member(method.name, method.desc);
			annotations.all(member, method.visibleAnnotations, method.invisibleAnnotations);
			annotations.generated(method);
		}
	}

	/** Those of one member, and those inside them, without recursion: a class may nest them as deep as it likes. */
	private void all(Member member, List<AnnotationNode> visible, List<AnnotationNode> invisible) {
		Deque<AnnotationNode> left = new ArrayDeque<>();
		for (List<AnnotationNode> annotations : Arrays.asList(visible, invisible)) {
			if (annotations != null) left.addAll(annotations);
		}
		while (!left.isEmpty()) one(left.pop(), member, left);
	}

	private void one(AnnotationNode annotation, Member member, Deque<AnnotationNode> left) {
		if (!annotation.desc.startsWith(MixinShape.PACKAGE) && !annotation.desc.startsWith(EXTRAS) || annotation.values == null) return;
		String type = annotation.desc.substring(annotation.desc.lastIndexOf('/') + 1, annotation.desc.length() - 1);
		// A @Desc needs its other attributes to say what its name is.
		String describes = type.equals("Desc") ? "value" : type.equals("Next") ? "name" : null;
		for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
			String attribute = (String) annotation.values.get(i);
			Object value = annotation.values.get(i + 1);
			if (value instanceof String text) {
				annotation.values.set(i + 1, attribute.equals(describes) ? new Kept(described(annotation, text)) : kept(type, attribute, text, member));
			} else if (value instanceof AnnotationNode nested) {
				left.push(nested);
			} else if (value instanceof List<?>) {
				@SuppressWarnings("unchecked")
				ListIterator<Object> items = ((List<Object>) value).listIterator();
				while (items.hasNext()) {
					Object item = items.next();
					if (item instanceof String text) items.set(kept(type, attribute, text, member));
					else if (item instanceof AnnotationNode nested) left.push(nested);
				}
			}
		}
	}

	private Kept kept(String type, String attribute, String text, Member member) {
		return new Kept(isKey(text) ? text : renamed(type, attribute, text, member));
	}

	/** Whether the refmap has it, which Mixin asks with and without its spaces. */
	private boolean isKey(String text) {
		return references.containsKey(text) || references.containsKey(text.replaceAll("\\s", ""));
	}

	private String renamed(String type, String attribute, String text, Member member) {
		return switch (attribute) {
			case "method" -> selectors.rename(text, Kind.METHOD, self, null);
			case "field" -> type.equals("Definition") ? selectors.rename(text, Kind.FIELD, self, null) : text;
			case "target" -> type.equals("At") ? selectors.rename(text, Kind.EITHER, self, null) : text;
			case "targets" -> type.equals("Mixin") ? selectors.className(text) : text;
			case "args" -> type.equals("At") ? argument(text) : text;
			case "stringValue" -> Texts.rename(text, names);
			case "aliases" -> alias(text, member);
			case "value" -> {
				if (type.equals("Accessor")) yield selectors.rename(text, Kind.FIELD, self, null);
				yield type.equals("Invoker") ? selectors.rename(text, Kind.METHOD, self, member.desc()) : text;
			}
			default -> text;
		};
	}

	/** One {@code key=value} of an injection point's arguments. */
	private String argument(String argument) {
		int equals = argument.indexOf('=');
		if (equals < 0) return argument;
		String key = argument.substring(0, equals);
		String value = argument.substring(equals + 1);
		if (isKey(value)) return argument;
		String renamed = switch (key) {
			case "target", "class" -> selectors.rename(value, Kind.EITHER, self, null);
			case "classValue" -> selectors.className(value);
			// A constant that the method holds, which is renamed there as any string is.
			case "ldc", "stringValue" -> Texts.rename(value, names);
			default -> value;
		};
		return key + "=" + renamed;
	}

	/** Another name that a shadow or overwrite may go by. */
	private String alias(String alias, Member member) {
		return member.desc().startsWith("(") ? names.method(self, alias, member.desc(), supertypes) : names.field(self, alias, supertypes);
	}

	/** The name that a {@code @Desc} gives, of the member that its owner, arguments and return type describe. */
	private String described(AnnotationNode desc, String name) {
		String owner = MixinShape.value(desc, "owner") instanceof Type type && type.getSort() == Type.OBJECT ? type.getInternalName() : self;
		Type result = MixinShape.value(desc, "ret") instanceof Type type ? type : Type.VOID_TYPE;
		List<Type> arguments = new ArrayList<>();
		for (Object argument : MixinShape.list(MixinShape.value(desc, "args"))) {
			if (argument instanceof Type type) arguments.add(type);
		}
		String method = names.method(owner, name, Type.getMethodDescriptor(result, arguments.toArray(Type[]::new)), supertypes);
		return method.equals(name) ? names.field(owner, name, supertypes) : method;
	}

	/**
	 * An accessor or invoker that names no target takes it from its own name, which stays. Where the game calls the target
	 * something else, the annotation has to say so.
	 */
	private void generated(MethodNode method) {
		AnnotationNode accessor = MixinShape.find(method.visibleAnnotations, method.invisibleAnnotations, "gen/Accessor");
		AnnotationNode annotation = accessor != null ? accessor
				: MixinShape.find(method.visibleAnnotations, method.invisibleAnnotations, "gen/Invoker");
		if (annotation == null || MixinShape.value(annotation, "value") instanceof Kept written && !written.text().isEmpty()) return;
		Matcher parts = GENERATED.matcher(method.name);
		// Those that make an object call the constructor.
		if (!parts.matches() || accessor == null && (parts.group(1).equals("new") || parts.group(1).equals("create"))) return;
		String rest = parts.group(2) + parts.group(3);
		boolean isUpper = rest.equals(rest.toUpperCase(Locale.ROOT));
		String target = (isUpper ? parts.group(2) : parts.group(2).toLowerCase(Locale.ROOT)) + parts.group(3);
		if (references.containsKey(target)) return;
		String renamed = accessor != null ? names.field(self, target, supertypes) : names.method(self, target, method.desc, supertypes);
		if (renamed.equals(target)) return;
		if (annotation.values == null) annotation.values = new ArrayList<>();
		int at = annotation.values.indexOf("value");
		if (at < 0) {
			annotation.values.add("value");
			annotation.values.add(new Kept(renamed));
		} else {
			annotation.values.set(at + 1, new Kept(renamed));
		}
	}
}
