package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/** {@code @Accessor} and {@code @Invoker}: the member they stand for must be the target's own. */
final class AccessorCheck {
	private static final Pattern NAME = Pattern.compile("^(get|set|is|invoke|call|new|create)([A-Z].*?)(_\\$md.*)?$");
	private static final Set<String> FIELD_PREFIXES = Set.of("get", "set", "is");
	private static final Set<String> METHOD_PREFIXES = Set.of("invoke", "call", "new", "create");
	private static final int MAX_NAME = 1_000;

	private final CheckContext context;
	private final MixinClass mixin;
	private final TargetClass target;
	private final MethodNode method;

	private AccessorCheck(CheckContext context, MixinClass mixin, TargetClass target, MethodNode method) {
		this.context = context;
		this.mixin = mixin;
		this.target = target;
		this.method = method;
	}

	static void check(CheckContext context, MixinClass mixin, TargetClass target, MethodNode method) {
		AccessorCheck check = new AccessorCheck(context, mixin, target, method);
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		if (isStatic && mixin.targets().size() > 1) check.report(Failure.MIXIN, "is static in a mixin with several targets", null);
		if (!isStatic && (method.access & Opcodes.ACC_ABSTRACT) == 0) check.report(Failure.MIXIN, "is not abstract", null);
		AnnotationNode accessor = Annotations.mixin(method, "gen/Accessor");
		if (accessor != null) {
			check.field(accessor, isStatic);
		} else {
			check.invoker(Annotations.mixin(method, "gen/Invoker"), isStatic);
		}
	}

	/**
	 * The method an {@code @Invoker} of a mixin's stands for in a target, as {@code name(args)ret}, or null where it names none:
	 * a constructor where it makes an object.
	 */
	static String invoked(MixinClass mixin, MethodNode method, String target, Budget budget) {
		AnnotationNode invoker = Annotations.mixin(method, "gen/Invoker");
		if (invoker == null) return null;
		String name = isFactory(invoker, method) ? "<init>" : named(mixin, invoker, method, METHOD_PREFIXES, budget);
		if (name == null) return null;
		String desc = mixin.retypeMethod(method.desc, target, budget);
		return name.equals("<init>") ? name + Type.getMethodDescriptor(Type.VOID_TYPE, Type.getArgumentTypes(desc)) : name + desc;
	}

	private static boolean isFactory(AnnotationNode invoker, MethodNode method) {
		return Annotations.string(invoker, "value", "").isEmpty() && (method.name.startsWith("new") || method.name.startsWith("create"))
				&& NAME.matcher(clipped(method.name)).matches();
	}

	private void field(AnnotationNode accessor, boolean isStatic) {
		Type[] arguments = Type.getArgumentTypes(method.desc);
		Type returned = Type.getReturnType(method.desc);
		boolean setter = returned.getSort() == Type.VOID;
		if (arguments.length != (setter ? 1 : 0)) {
			report(setter ? "is a setter that doesn't take exactly one argument" : "is a getter that takes arguments", null);
			return;
		}
		String name = targetName(accessor, FIELD_PREFIXES);
		if (name == null) return;
		String desc = mixin.retype(setter ? arguments[0] : returned, target.name()).getDescriptor();
		Integer access = find(target.info().fields(), name + ":" + desc);
		if (access == null) {
			report("finds no field " + name + ":" + desc + " in " + target.name(),
					context.mayBeAdded(target.name(), mixin.name(), name, name + ":" + desc));
		} else if (isStatic && (access & Opcodes.ACC_STATIC) == 0) {
			report("is static but the field " + name + " is not", added(name + ":" + desc));
		}
	}

	private void invoker(AnnotationNode invoker, boolean isStatic) {
		String name = isFactory(invoker, method) ? "<init>" : targetName(invoker, METHOD_PREFIXES);
		if (name == null) return;
		String desc = mixin.retypeMethod(method.desc, target.name(), context.budget());
		if (name.equals("<init>")) {
			if (!isStatic) report("makes an object but is not static", null);
			String constructor = "<init>" + Type.getMethodDescriptor(Type.VOID_TYPE, Type.getArgumentTypes(desc));
			if (!target.info().methods().containsKey(constructor)) report("finds no constructor " + constructor + " in " + target.name(), null);
			return;
		}
		Integer access = find(target.info().methods(), name + desc);
		if (access == null) {
			report("finds no method " + name + desc + " in " + target.name(),
					context.mayBeAdded(target.name(), mixin.name(), name, name + desc));
		} else if (isStatic && (access & Opcodes.ACC_STATIC) == 0) {
			report("is static but the method " + name + " is not", added(name + desc));
		}
	}

	private String added(String entry) {
		return target.isAddition(entry) ? "a mixin adds that member" : null;
	}

	/** As {@link #named}, saying why where there is no name to be had. */
	private String targetName(AnnotationNode annotation, Set<String> prefixes) {
		String name = named(mixin, annotation, method, prefixes, context.budget());
		if (name == null && Annotations.string(annotation, "value", "").isEmpty()) report("names no member, and its name doesn't say one", null);
		return name;
	}

	/** The member's name as the annotation gives it, or as the method's own does; {@code null} where neither can be used. */
	private static String named(MixinClass mixin, AnnotationNode annotation, MethodNode method, Set<String> prefixes, Budget budget) {
		String value = Annotations.string(annotation, "value", "");
		if (!value.isEmpty()) {
			Selector selector = Selector.parse(mixin.resolve(value), false, budget);
			return selector == null ? null : selector.name();
		}
		Matcher matcher = NAME.matcher(clipped(method.name));
		if (!matcher.matches()) return null;
		// Mixin only warns about a prefix of the other kind, and takes the whole name.
		if (!prefixes.contains(matcher.group(1))) return resolved(mixin, method.name, budget);
		String rest = matcher.group(2);
		if (rest.equals(rest.toUpperCase(Locale.ROOT))) return resolved(mixin, rest, budget);
		return resolved(mixin, rest.substring(0, 1).toLowerCase(Locale.ROOT) + rest.substring(1), budget);
	}

	/** Mixin looks a name up in the refmap that it made of the method's own, as it does one that the annotation gives. */
	private static String resolved(MixinClass mixin, String name, Budget budget) {
		Selector selector = Selector.parse(mixin.resolve(name), false, budget);
		return selector == null ? name : selector.name();
	}

	private static String clipped(String name) {
		return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
	}

	/** The member by its exact name, else the only one whose name differs in case alone. */
	private Integer find(Map<String, Integer> members, String entry) {
		Integer exact = members.get(entry);
		if (exact != null) return exact;
		context.budget().spend(members.size());
		Integer found = null;
		int count = 0;
		for (Map.Entry<String, Integer> member : members.entrySet()) {
			if (member.getKey().equalsIgnoreCase(entry)) {
				found = member.getValue();
				count++;
			}
		}
		return count == 1 ? found : null;
	}

	private void report(String what, String doubt) {
		report(Failure.APPLYING, what, doubt);
	}

	private void report(Failure failure, String what, String doubt) {
		boolean dynamic = Annotations.mixin(method, "Dynamic") != null;
		context.findings().add(failure, mixin.name(), target.name(), "the accessor " + method.name + " " + what,
				dynamic ? "the member is @Dynamic" : doubt);
	}
}
