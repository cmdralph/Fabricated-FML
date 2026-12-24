package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/**
 * One injector handler against one target class: the methods its selectors name, the instructions its points pick in them,
 * whether the handler fits there, and whether that makes as many injections as it needs.
 */
final class InjectorCheck {
	private final CheckContext context;
	private final MixinConfig config;
	private final InjectorGroups groups;
	private final MixinClass mixin;
	private final TargetClass target;
	private MethodNode handler;
	private AnnotationNode injector;
	private InjectorType type;
	/** Whether which methods the handler goes into can't be told from what it says. */
	private boolean cannotTell;

	/** What the selectors and points of the handler come to. */
	private static final class Count {
		int injections;
		boolean unknown;
	}

	InjectorCheck(CheckContext context, MixinConfig config, InjectorGroups groups, MixinClass mixin, TargetClass target) {
		this.context = context;
		this.config = config;
		this.groups = groups;
		this.mixin = mixin;
		this.target = target;
	}

	void check(MethodNode method, AnnotationNode annotation) {
		handler = method;
		injector = annotation;
		cannotTell = false;
		type = InjectorType.of(annotation);
		AnnotationNode group = Annotations.find(handler.visibleAnnotations, handler.invisibleAnnotations,
				Annotations.INJECTION_PACKAGE + "Group;");
		String groupName = Annotations.string(group, "name", "default");
		boolean grouped = !groupName.equals("default");
		int require = Annotations.number(injector, "require", -1);
		if (require < 0) require = grouped ? 0 : config.require();

		List<String> selectors = Annotations.strings(injector, "method");
		List<MethodNode> methods = methods(selectors);
		Count count = new Count();
		String missing = null;
		if (cannotTell && context.notes() != null) context.notes().anyMethod(mixin.name(), handler);
		if (methods == null) {
			count.unknown = true;
		} else if (methods.isEmpty()) {
			missing = addedMethod(selectors);
			String message = name() + " finds no method " + String.join(", ", selectors) + " in " + target.name();
			report(require > 0 ? Failure.APPLYING : Failure.WARNING, message, missing);
		} else {
			for (MethodNode targeted : methods) count(targeted, methods.size(), count);
		}
		if (grouped) {
			groups.add(mixin.name(), target.name(), groupName, group, count.injections, count.unknown, doubt(missing));
		}
		if (methods != null && !methods.isEmpty() && !count.unknown) judge(count, require, grouped);
	}

	/** The methods the handler goes into; {@code null} where that can't be told or Mixin stops over a selector. */
	private List<MethodNode> methods(List<String> selectors) {
		// Targets written as @Desc, or none at all, are not judged.
		cannotTell = selectors.isEmpty() || Annotations.value(injector, "target") != null;
		if (cannotTell) return null;
		ClassNode node = target.node();
		if (node == null) {
			cannotTell = true;
			report(Failure.WARNING, "the target can't be read, so " + name() + " is not checked", null);
			return null;
		}
		return select(node, selectors);
	}

	private void judge(Count count, int require, boolean grouped) {
		if (count.injections < require) {
			report(Failure.INJECTION, name() + " needs " + require + " injections (require) but finds " + count.injections, null);
		} else if (count.injections == 0 && !grouped) {
			report(Failure.WARNING, name() + " finds nothing to inject into", null);
		}
		int allow = Annotations.number(injector, "allow", -1);
		boolean countsAreExact = type != InjectorType.MODIFY_VARIABLE && !HandlerSignature.capturesLocals(injector);
		if (allow >= 0 && countsAreExact && count.injections > Math.max(Math.max(require, 1), allow)) {
			report(Failure.INJECTION, name() + " allows " + allow + " injections (allow) but finds " + count.injections, null);
		}
	}

	/** The methods the selectors name, in order. */
	private List<MethodNode> select(ClassNode node, List<String> selectors) {
		Set<MethodNode> selected = new LinkedHashSet<>();
		for (String written : selectors) {
			Selector selector = Selector.parse(mixin.resolve(written), false, context.budget());
			if (selector == null) {
				cannotTell = true;
				return null;
			}
			List<MethodNode> matched = matching(node, selector);
			if (matched.size() < selector.min()) {
				report(Failure.APPLYING, name() + " needs " + selector.min() + " methods for " + written + " but finds " + matched.size(),
						addedMethod(selectors));
				return null;
			}
			selected.addAll(matched);
		}
		return new ArrayList<>(selected);
	}

	private List<MethodNode> matching(ClassNode node, Selector selector) {
		context.budget().spend(node.methods.size());
		List<MethodNode> matched = new ArrayList<>();
		for (MethodNode method : node.methods) {
			if (matched.size() >= selector.max()) break;
			if (selector.matches(target.name(), method.name, method.desc, context.budget())
					&& (selector.max() <= 1 || takenAmongSeveral(method))) {
				matched.add(method);
			}
		}
		return matched;
	}

	/**
	 * A selector that may take several methods leaves out those another mixin merged in, and the static ones where the
	 * handler is not static.
	 */
	private boolean takenAmongSeveral(MethodNode method) {
		if ((method.access & Opcodes.ACC_STATIC) != 0 && (handler.access & Opcodes.ACC_STATIC) == 0) return false;
		return Annotations.mixin(method, "transformer/meta/MixinMerged") == null;
	}

	/** Why a method that isn't there now may be when the injector applies. */
	private String addedMethod(List<String> selectors) {
		for (String written : selectors) {
			Selector selector = Selector.parse(mixin.resolve(written), false, context.budget());
			if (selector == null || selector.name() == null) continue;
			if (context.addsMethod(target.name(), selector.name())) return "one of the mod's mixins adds it";
			context.budget().spend(target.info().methods().size());
			String prefix = selector.name() + "(";
			if (target.info().methods().keySet().stream().anyMatch(entry -> entry.startsWith(prefix) && target.isAddition(entry))) {
				return "a mixin adds it";
			}
			String doubt = CheckContext.mayBeAdded(selector.name());
			if (doubt != null) return doubt;
		}
		return null;
	}

	private void count(MethodNode method, int targeted, Count count) {
		if (method.instructions.size() == 0) {
			count.unknown = true;
			return;
		}
		InjectionPoints points = new InjectionPoints(method, mixin::resolve, context.budget(), context.level());
		PointNotes notes = context.notes();
		boolean isLate = context.level() < MixinLevel.V0_17_1 && method.name.startsWith("<");
		List<MethodNode> brought = isLate ? context.initialisers(target.name(), method) : List.of();
		if (notes != null) notes.injector(mixin.name(), handler, method);
		boolean isAnyUntold = false;
		// Mixin injects once at an instruction, however many points pick it.
		Set<AbstractInsnNode> found = new LinkedHashSet<>();
		if (type == InjectorType.WRAP_METHOD) {
			found.add(null);
		} else if (type == InjectorType.MODIFY_CONSTANT) {
			List<AnnotationNode> constants = Annotations.annotations(injector, "constant");
			if (constants.isEmpty()) count.unknown = true;
			for (int i = 0; i < constants.size(); i++) {
				List<AbstractInsnNode> picked = points.constant(constants.get(i), slices());
				if (notes != null) {
					boolean isUntold = isLate && points.countsInitialisersFor(constants.get(i), slices(), brought);
					isAnyUntold |= isUntold;
					notes.point(mixin.name(), handler, method, i, constants.get(i), picked, isUntold);
				}
				add(found, picked, count);
			}
		} else {
			List<AnnotationNode> ats = Annotations.annotations(injector, "at");
			if (ats.isEmpty()) count.unknown = true;
			for (int i = 0; i < ats.size(); i++) {
				List<AbstractInsnNode> picked = type.hasSliceIds() ? points.at(ats.get(i), slices()) : points.atInOnlySlice(ats.get(i), slices());
				if (notes != null) {
					boolean isUntold = isLate && points.countsInitialisers(ats.get(i), slices(), brought);
					isAnyUntold |= isUntold;
					notes.point(mixin.name(), handler, method, i, ats.get(i), picked, isUntold);
				}
				add(found, picked, count);
			}
		}
		if (points.refusal() != null) report(Failure.APPLYING, name() + " can't go into " + method.name + method.desc + ": " + points.refusal(), null);
		if (found.isEmpty()) {
			if (notes != null && !count.unknown && !isAnyUntold) notes.idle(mixin.name(), handler, method);
			return;
		}
		if (type == InjectorType.INJECT && Annotations.flag(injector, "cancellable") && method.name.equals("<init>")) {
			report(Failure.APPLYING, name() + " is cancellable, which Mixin refuses in a constructor", null);
		}
		context.budget().spend(mixin.retypedLength(handler.desc, target.name()));
		HandlerSignature signature = new HandlerSignature(mixin, target.name(), handler, method);
		for (AbstractInsnNode insn : found) {
			context.budget().spend(handler.desc.length());
			modifiers(method, points, insn);
			String problem = signature.problem(type, injector, insn);
			if (problem != null) {
				// @Inject skips a method its handler doesn't fit where it names several.
				if (type == InjectorType.INJECT && targeted > 1) continue;
				report(Failure.APPLYING, name() + " doesn't fit " + method.name + method.desc + ": " + problem, signatureDoubt());
			}
			count.injections++;
		}
	}

	private static void add(Set<AbstractInsnNode> found, List<AbstractInsnNode> more, Count count) {
		if (more == null) {
			count.unknown = true;
		} else {
			found.addAll(more);
		}
	}

	private List<AnnotationNode> slices() {
		return Annotations.annotations(injector, "slice");
	}

	/** A handler that is not static needs an object: there is none in a static method, nor yet before {@code super()}. */
	private void modifiers(MethodNode method, InjectionPoints points, AbstractInsnNode insn) {
		if ((handler.access & Opcodes.ACC_STATIC) != 0 || type == InjectorType.OTHER) return;
		if ((method.access & Opcodes.ACC_STATIC) != 0) {
			if (type != InjectorType.MODIFY_VARIABLE) {
				report(Failure.APPLYING, name() + " is not static but " + method.name + " is", null);
			}
		} else if (insn != null && method.name.equals("<init>") && target.info().superName() != null
				&& points.beforeDelegate(insn)) {
			report(Failure.APPLYING, name() + " is not static but injects before this() or super() has been called", null);
		}
	}

	private String signatureDoubt() {
		if (type == InjectorType.MODIFY_VARIABLE) return "the variable it changes is only found while applying";
		if (type != InjectorType.INJECT) return null;
		if (mixin.node().methods.stream().anyMatch(this::isSurrogate)) return "a @Surrogate of the handler may fit";
		return HandlerSignature.capturesLocals(injector) ? "it captures locals" : null;
	}

	/** Mixin takes a {@code @Surrogate} of the handler's name where the handler doesn't fit. */
	private boolean isSurrogate(MethodNode method) {
		return method.name.equals(handler.name) && Annotations.find(method.visibleAnnotations, method.invisibleAnnotations,
				Annotations.INJECTION_PACKAGE + "Surrogate;") != null;
	}

	private String name() {
		return "@" + injector.desc.substring(injector.desc.lastIndexOf('/') + 1, injector.desc.length() - 1) + " " + handler.name;
	}

	private String doubt(String other) {
		return Annotations.mixin(handler, "Dynamic") != null ? "the handler is @Dynamic" : other;
	}

	private void report(Failure failure, String message, String doubt) {
		context.findings().add(failure, mixin.name(), target.name(), message, doubt(doubt));
	}
}
