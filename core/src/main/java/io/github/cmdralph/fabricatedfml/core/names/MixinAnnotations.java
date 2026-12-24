package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.names.ClassRenamer.Kept;
import io.github.cmdralph.fabricatedfml.core.names.Selectors.Kind;

/**
 * Puts the game's names into the strings of a mixin class's annotations, those of Mixin and MixinExtras. A string that the
 * class's refmap has stays, since it is the key: the refmap's value is what gets renamed. Every string of these
 * annotations is left {@link Kept}, so that {@link ClassRenamer} doesn't take one for a name on its own.
 *
 * <p>The targets of a mixin may call one method differently. An injector's list of selectors then names each; whatever holds
 * one name only is doubted.
 */
final class MixinAnnotations {
	private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";
	/** With which the name of an accessor or invoker starts that Mixin reads the target off. */
	private static final List<String> VERBS = List.of("get", "is", "set", "call", "invoke", "new", "create");
	/** Where Mixin cuts such a name off: what follows is not the target's. */
	private static final String ADDED = "_$md";

	/** The annotated method or field; a class has neither name nor descriptor. */
	private record Member(String name, String desc) {
		static final Member NONE = new Member("", "");
	}

	private final Names names;
	private final Names.Supertypes supertypes;
	private final Selectors selectors;
	private final String self;
	private final List<String> targets;
	private final Map<String, String> references;
	private final Consumer<String> doubts;

	private MixinAnnotations(Names names, Names.Supertypes supertypes, String self, List<String> targets, Map<String, String> references,
			Consumer<String> doubts) {
		this.names = names;
		this.supertypes = supertypes;
		this.selectors = new Selectors(names, supertypes);
		this.self = self;
		this.targets = targets;
		this.references = references;
		this.doubts = doubts;
	}

	/**
	 * Changes the annotations of a mixin class, which still has the names that its jar uses.
	 *
	 * @param supertypes has the mixin's targets above the mixin
	 * @param references the class's refmap
	 * @param doubts     is told what may not be found in one of the targets
	 */
	static void rename(ClassNode node, Names names, Names.Supertypes supertypes, Map<String, String> references, Consumer<String> doubts) {
		MixinShape shape = MixinShape.read(node, references);
		MixinAnnotations annotations = new MixinAnnotations(names, supertypes, node.name, shape.targets(), references, doubts);
		annotations.all(Member.NONE, node.visibleAnnotations, node.invisibleAnnotations);
		for (FieldNode field : node.fields) {
			if (MixinShape.find(field.visibleAnnotations, field.invisibleAnnotations, "Shadow") != null) {
				annotations.compare(field.name, field.name, target -> names.field(target, field.name, supertypes));
			}
			annotations.all(new Member(field.name, field.desc), field.visibleAnnotations, field.invisibleAnnotations);
		}
		for (MethodNode method : node.methods) {
			Fence.check();
			Member member = new Member(method.name, method.desc);
			// Shadows, overwrites and whatever else is merged into the targets have a name that the game may call.
			if (!method.name.startsWith("<")) {
				String called = method.name.substring(shape.prefixes().getOrDefault(method.name + method.desc, "").length());
				annotations.compare(method.name, called, target -> names.method(target, called, method.desc, supertypes));
			}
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
					if (item instanceof String text && attribute.equals("method")) {
						List<Kept> each = injected(type, text, member);
						items.set(each.get(0));
						each.subList(1, each.size()).forEach(items::add);
					} else if (item instanceof String text) items.set(kept(type, attribute, text, member));
					else if (item instanceof AnnotationNode nested) left.push(nested);
				}
			}
		}
	}

	/**
	 * What takes the place of one selector of an injector's list: itself, or one for each name of the method in the targets.
	 * Those stand in the annotation, as the refmap holds one value for a key.
	 */
	private List<Kept> injected(String type, String text, Member member) {
		Fence.check();
		List<String> each = selectors.forEach(isKey(text) ? reference(text) : text, targets);
		return each.isEmpty() ? List.of(kept(type, "method", text, member)) : each.stream().map(Kept::new).toList();
	}

	private Kept kept(String type, String attribute, String text, Member member) {
		// An annotation can list one long string a hundred thousand times.
		Fence.check();
		boolean isKey = isKey(text);
		Kind kind = kind(type, attribute);
		if (kind != null && targets.size() > 1) {
			String meant = isKey ? reference(text) : text;
			String descriptor = type.equals("Invoker") ? member.desc() : null;
			compare(meant, Selectors.bareName(meant), target -> selectors.rename(meant, kind, target, descriptor));
		}
		return new Kept(isKey ? text : renamed(type, attribute, text, member));
	}

	/** What an attribute's selector names, or null where it holds none. */
	private static Kind kind(String type, String attribute) {
		return switch (attribute) {
			case "method" -> Kind.METHOD;
			case "field" -> type.equals("Definition") ? Kind.FIELD : null;
			case "target" -> type.equals("At") ? Kind.EITHER : null;
			case "value" -> type.equals("Accessor") ? Kind.FIELD : type.equals("Invoker") ? Kind.METHOD : null;
			default -> null;
		};
	}

	/**
	 * Doubts what is written once and stands for another name in another target. A target says nothing that doesn't declare a
	 * method of that name, or, for a field, leaves it as it is written.
	 *
	 * @param name that of the member, as far as it is written apart from its owner
	 */
	private void compare(String written, String name, UnaryOperator<String> renamedFor) {
		if (targets.size() < 2) return;
		boolean isListed = names.isListed(name);
		List<String> each = targets.stream().filter(target -> {
			Fence.check();
			return !isListed || names.declared(target, name, "", supertypes) != null;
		}).map(renamedFor).filter(renamed -> isListed || !renamed.equals(written)).distinct().limit(2).toList();
		if (each.size() > 1) doubts.accept(written + " is " + each.get(0) + " in one target and " + each.get(1) + " in another, and is written once");
	}

	/** Whether the refmap has it, which Mixin asks with and without its spaces. No key is longer than a selector. */
	private boolean isKey(String text) {
		if (references.isEmpty()) return false;
		return references.containsKey(text) || text.length() <= Selectors.MAX_LENGTH && references.containsKey(text.replaceAll("\\s", ""));
	}

	/** What the refmap says that a key stands for. */
	private String reference(String key) {
		String value = references.get(key);
		return value != null ? value : references.get(key.replaceAll("\\s", ""));
	}

	private String renamed(String type, String attribute, String text, Member member) {
		Kind kind = kind(type, attribute);
		if (kind != null) return selectors.rename(text, kind, self, type.equals("Invoker") ? member.desc() : null);
		return switch (attribute) {
			case "targets" -> type.equals("Mixin") ? selectors.className(text) : text;
			case "args" -> type.equals("At") ? argument(text) : text;
			case "stringValue" -> Texts.rename(text, names, supertypes);
			case "aliases" -> alias(text, member);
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
			case "ldc", "stringValue" -> Texts.rename(value, names, supertypes);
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

	private static boolean isFollowedByCapital(String name, String verb) {
		if (name.length() <= verb.length() || !name.startsWith(verb)) return false;
		char next = name.charAt(verb.length());
		return next >= 'A' && next <= 'Z';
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
		String name = method.name;
		String verb = VERBS.stream().filter(one -> isFollowedByCapital(name, one)).findFirst().orElse(null);
		// Those that make an object call the constructor.
		if (verb == null || accessor == null && (verb.equals("new") || verb.equals("create"))) return;
		int added = name.indexOf(ADDED, verb.length() + 1);
		String rest = name.substring(verb.length(), added < 0 ? name.length() : added);
		boolean isUpper = rest.equals(rest.toUpperCase(Locale.ROOT));
		String target = isUpper ? rest : rest.substring(0, 1).toLowerCase(Locale.ROOT) + rest.substring(1);
		if (references.containsKey(target)) return;
		compare(target, target, owner -> accessor != null ? names.field(owner, target, supertypes) : names.method(owner, target, method.desc, supertypes));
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
