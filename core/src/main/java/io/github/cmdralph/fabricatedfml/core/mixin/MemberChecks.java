package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/** The members of a mixin that Mixin matches against the target's own: shadows, overwrites, accessors and the rest. */
final class MemberChecks {
	private final CheckContext context;
	private final MixinConfig config;
	private final MixinClass mixin;
	private final TargetClass target;

	private MemberChecks(CheckContext context, MixinConfig config, MixinClass mixin, TargetClass target) {
		this.context = context;
		this.config = config;
		this.mixin = mixin;
		this.target = target;
	}

	static void check(CheckContext context, MixinConfig config, MixinClass mixin, TargetClass target) {
		MemberChecks checks = new MemberChecks(context, config, mixin, target);
		for (FieldNode field : mixin.node().fields) checks.field(field);
		for (MethodNode method : mixin.node().methods) checks.method(method);
	}

	private void field(FieldNode field) {
		context.budget().spend(1);
		if ((field.access & Opcodes.ACC_SYNTHETIC) != 0) return;
		AnnotationNode shadow = Annotations.mixin(field, "Shadow");
		boolean isStatic = (field.access & Opcodes.ACC_STATIC) != 0;
		boolean dynamic = Annotations.mixin(field, "Dynamic") != null;
		if (isStatic && (field.access & Opcodes.ACC_PRIVATE) == 0 && shadow == null) {
			report(Failure.MIXIN, "the static field " + field.name + " is not private", dynamic, null);
		}
		String desc = mixin.retypeField(field.desc, target.name(), context.budget());
		boolean unique = Annotations.mixin(field, "Unique") != null;
		Map<String, Integer> fields = target.info().fields();
		if (shadow == null) {
			String entry = field.name + ":" + desc;
			Integer existing = fields.get(entry);
			if (existing != null && !unique && isStatic != ((existing & Opcodes.ACC_STATIC) != 0) && !target.isAddition(entry)) {
				report(Failure.MIXIN, "the field " + field.name + " differs from the target's in being static", dynamic, null);
			}
			return;
		}
		if (unique) report(Failure.MIXIN, "the @Shadow field " + field.name + " is also @Unique", dynamic, null);
		for (String name : names(field.name, shadow)) {
			Integer existing = fields.get(name + ":" + desc);
			if (existing == null) continue;
			if (isStatic != ((existing & Opcodes.ACC_STATIC) != 0)) {
				report(Failure.MIXIN, "the @Shadow field " + field.name + " differs from the target's in being static", dynamic,
						added(name + ":" + desc));
			}
			return;
		}
		report(Failure.MIXIN, "@Shadow field " + field.name + ":" + desc + " is not in " + target.name(), dynamic,
				context.mayBeAdded(target.name(), mixin.name(), field.name, field.name + ":" + desc));
	}

	private void method(MethodNode method) {
		context.budget().spend(1);
		boolean generated = (method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<");
		if (generated || InjectorType.annotation(method) != null) return;
		if (MixinClass.isAccessor(method)) {
			AccessorCheck.check(context, mixin, target, method);
			return;
		}
		if (Annotations.find(method.visibleAnnotations, method.invisibleAnnotations,
				Annotations.INJECTION_PACKAGE + "Surrogate;") != null) return;
		AnnotationNode shadow = Annotations.mixin(method, "Shadow");
		AnnotationNode overwrite = Annotations.mixin(method, "Overwrite");
		if (shadow != null) {
			shadow(method, shadow);
		} else if (overwrite != null) {
			overwrite(method, overwrite);
		} else {
			merged(method);
		}
	}

	private void shadow(MethodNode method, AnnotationNode shadow) {
		String prefix = Annotations.string(shadow, "prefix", "shadow$");
		String name = method.name.startsWith(prefix) ? method.name.substring(prefix.length()) : method.name;
		declared(method, names(name, shadow), "@Shadow");
	}

	private void overwrite(MethodNode method, AnnotationNode overwrite) {
		if (Annotations.mixin(method, "Intrinsic") != null) {
			report(Failure.APPLYING, "the method " + method.name + " is both @Overwrite and @Intrinsic", isDynamic(method), null);
		}
		declared(method, names(method.name, overwrite), "@Overwrite");
	}

	/** A shadow or an overwrite: the target must declare the method itself, static or not as the mixin's is. */
	private void declared(MethodNode method, List<String> names, String annotation) {
		String desc = mixin.retypeMethod(method.desc, target.name(), context.budget());
		for (String name : names) {
			Integer existing = target.info().methods().get(name + desc);
			if (existing == null) continue;
			if ((method.access & Opcodes.ACC_STATIC) != (existing & Opcodes.ACC_STATIC)) {
				report(Failure.MIXIN, "the " + annotation + " method " + method.name + " differs from the target's in being static",
						isDynamic(method), added(name + desc));
			}
			return;
		}
		report(Failure.MIXIN, annotation + " method " + names.get(0) + desc + " is not declared in " + target.name(),
				isDynamic(method), context.mayBeAdded(target.name(), mixin.name(), names.get(0), names.get(0) + desc));
	}

	/** A method Mixin copies into the target as it is. */
	private void merged(MethodNode method) {
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		if (isStatic && (method.access & Opcodes.ACC_PRIVATE) == 0) {
			report(Failure.APPLYING, "the static method " + method.name + " is not private", isDynamic(method), null);
		}
		boolean declaredAsSuch = (method.access & Opcodes.ACC_ABSTRACT) != 0 || Annotations.mixin(method, "Unique") != null
				|| Annotations.mixin(method, "Intrinsic") != null;
		String entry = method.name + mixin.retypeMethod(method.desc, target.name(), context.budget());
		// One that only a mixin adds, this one perhaps in an earlier look at the game, is not the target's own.
		if (config.overwritesNeedAnnotations() && !declaredAsSuch && target.info().methods().containsKey(entry)
				&& !target.isAddition(entry)) {
			report(Failure.APPLYING, "the method " + method.name + " overwrites the target's without @Overwrite, which the config requires",
					isDynamic(method), null);
		}
	}

	/** A mixin's addition is taken as public and not static: nothing more is known of it. */
	private String added(String entry) {
		return target.isAddition(entry) ? "a mixin adds that member" : null;
	}

	private static List<String> names(String name, AnnotationNode annotation) {
		List<String> names = new ArrayList<>();
		names.add(name);
		names.addAll(Annotations.strings(annotation, "aliases"));
		return names;
	}

	private static boolean isDynamic(MethodNode method) {
		return Annotations.mixin(method, "Dynamic") != null;
	}

	private void report(Failure failure, String message, boolean dynamic, String doubt) {
		context.findings().add(failure, mixin.name(), target.name(), message, dynamic ? "the member is @Dynamic" : doubt);
	}
}
