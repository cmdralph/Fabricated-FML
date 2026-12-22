package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.List;

import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

/** The injectors of Mixin and MixinExtras. */
enum InjectorType {
	INJECT(Annotations.INJECTION_PACKAGE + "Inject;"),
	REDIRECT(Annotations.INJECTION_PACKAGE + "Redirect;"),
	MODIFY_ARG(Annotations.INJECTION_PACKAGE + "ModifyArg;"),
	MODIFY_ARGS(Annotations.INJECTION_PACKAGE + "ModifyArgs;"),
	MODIFY_VARIABLE(Annotations.INJECTION_PACKAGE + "ModifyVariable;"),
	MODIFY_CONSTANT(Annotations.INJECTION_PACKAGE + "ModifyConstant;"),
	WRAP_OPERATION(Annotations.EXTRAS_PACKAGE + "injector/wrapoperation/WrapOperation;"),
	WRAP_METHOD(Annotations.EXTRAS_PACKAGE + "injector/wrapmethod/WrapMethod;"),
	MODIFY_EXPRESSION_VALUE(Annotations.EXTRAS_PACKAGE + "injector/ModifyExpressionValue;"),
	MODIFY_RETURN_VALUE(Annotations.EXTRAS_PACKAGE + "injector/ModifyReturnValue;"),
	MODIFY_RECEIVER(Annotations.EXTRAS_PACKAGE + "injector/ModifyReceiver;"),
	WRAP_WITH_CONDITION(Annotations.EXTRAS_PACKAGE + "injector/v2/WrapWithCondition;"),
	WRAP_WITH_CONDITION_V1(Annotations.EXTRAS_PACKAGE + "injector/WrapWithCondition;"),
	/** One of MixinExtras' that isn't known here: it is counted, its handler isn't judged. */
	OTHER("");

	private final String desc;

	InjectorType(String desc) {
		this.desc = desc;
	}

	static InjectorType of(AnnotationNode annotation) {
		for (InjectorType type : values()) {
			if (type.desc.equals(annotation.desc)) return type;
		}
		return OTHER;
	}

	/**
	 * Whether an {@code @At} picks its slice by id. Mixin's other injectors have one slice for all their points, whatever
	 * the slice or the {@code @At} calls it; MixinExtras' have ids.
	 */
	boolean hasSliceIds() {
		return this != REDIRECT && this != MODIFY_ARG && this != MODIFY_ARGS && this != MODIFY_VARIABLE;
	}

	/** The annotation that makes a method an injector's handler, or {@code null}. */
	static AnnotationNode annotation(MethodNode method) {
		AnnotationNode found = annotation(method.visibleAnnotations);
		return found != null ? found : annotation(method.invisibleAnnotations);
	}

	private static AnnotationNode annotation(List<AnnotationNode> annotations) {
		if (annotations == null) return null;
		for (AnnotationNode annotation : annotations) {
			if (annotation.desc.startsWith(Annotations.EXTRAS_PACKAGE + "injector/")) return annotation;
			if (annotation.desc.startsWith(Annotations.INJECTION_PACKAGE) && of(annotation) != OTHER) return annotation;
		}
		return null;
	}
}
