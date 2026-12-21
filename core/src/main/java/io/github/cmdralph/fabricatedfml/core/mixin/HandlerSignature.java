package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Whether a handler takes and returns what its injector will give it at one instruction of one method. MixinExtras'
 * sugared parameters are left aside, and {@code @Coerce} lets a type differ.
 */
final class HandlerSignature {
	private static final Type OBJECT = Type.getObjectType("java/lang/Object");
	private static final Type OPERATION = Type.getObjectType("com/llamalad7/mixinextras/injector/wrapoperation/Operation");
	private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
	private static final Type ARGS = Type.getObjectType("org/spongepowered/asm/mixin/injection/invoke/arg/Args");

	private final List<Type> parameters = new ArrayList<>();
	private final List<Boolean> coerced = new ArrayList<>();
	private final Type returned;
	private final boolean coercedReturn;
	private final String target;
	private final MethodNode method;
	private final Type[] methodArguments;

	HandlerSignature(MixinClass mixin, String target, MethodNode handler, MethodNode method) {
		Type[] declared = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < declared.length; i++) {
			if (has(handler.visibleParameterAnnotations, i, Annotations.EXTRAS_PACKAGE + "sugar/")
					|| has(handler.invisibleParameterAnnotations, i, Annotations.EXTRAS_PACKAGE + "sugar/")) continue;
			parameters.add(mixin.retype(declared[i], target));
			coerced.add(has(handler.visibleParameterAnnotations, i, Annotations.INJECTION_PACKAGE + "Coerce;")
					|| has(handler.invisibleParameterAnnotations, i, Annotations.INJECTION_PACKAGE + "Coerce;"));
		}
		returned = mixin.retype(Type.getReturnType(handler.desc), target);
		coercedReturn = Annotations.find(handler.visibleAnnotations, handler.invisibleAnnotations,
				Annotations.INJECTION_PACKAGE + "Coerce;") != null;
		this.target = target;
		this.method = method;
		methodArguments = Type.getArgumentTypes(method.desc);
	}

	private static boolean has(List<AnnotationNode>[] annotations, int index, String prefix) {
		if (annotations == null || index >= annotations.length || annotations[index] == null) return false;
		return annotations[index].stream().anyMatch(annotation -> annotation.desc.startsWith(prefix));
	}

	/**
	 * @param insn the instruction injected at; {@code null} for {@code @WrapMethod}, which has none
	 * @return what Mixin would refuse, or {@code null} where the handler fits or it can't be told
	 */
	String problem(InjectorType type, AnnotationNode injector, AbstractInsnNode insn) {
		return switch (type) {
			case INJECT -> callback(injector);
			case WRAP_METHOD -> wrapMethod();
			case REDIRECT -> operation(insn, false);
			case WRAP_OPERATION -> operation(insn, true);
			case MODIFY_ARG -> insn instanceof MethodInsnNode call ? argument(call, Annotations.number(injector, "index", -1)) : null;
			case MODIFY_ARGS -> insn instanceof MethodInsnNode call ? arguments(call) : null;
			case MODIFY_VARIABLE -> returned.getSort() == Type.VOID ? "the handler returns nothing" : expect(List.of(returned), returned);
			case MODIFY_CONSTANT -> constant(insn);
			case MODIFY_EXPRESSION_VALUE -> expressionValue(insn);
			case MODIFY_RETURN_VALUE -> returnValue(insn);
			case WRAP_WITH_CONDITION, WRAP_WITH_CONDITION_V1 -> condition(insn);
			case MODIFY_RECEIVER -> receiver(insn);
			case OTHER -> null;
		};
	}

	private boolean fits(int index, Type expected) {
		return parameters.get(index).equals(expected) || coerced.get(index) && alike(parameters.get(index), expected);
	}

	private boolean returnFits(Type expected) {
		return returned.equals(expected) || coercedReturn && alike(returned, expected);
	}

	private static boolean alike(Type a, Type b) {
		return isReference(a) ? isReference(b) : a.getSize() == b.getSize() && !isReference(b);
	}

	private static boolean isReference(Type type) {
		return type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY;
	}

	/** The handler takes {@code fixed}, then optionally the target method's first parameters, and returns {@code result}. */
	private String expect(List<Type> fixed, Type result) {
		boolean fits = returnFits(result) && parameters.size() >= fixed.size() && parameters.size() <= fixed.size() + methodArguments.length;
		for (int i = 0; fits && i < parameters.size(); i++) {
			fits = fits(i, i < fixed.size() ? fixed.get(i) : methodArguments[i - fixed.size()]);
		}
		return fits ? null : wanted(fixed, result);
	}

	private static String wanted(List<Type> parameters, Type result) {
		return "the handler should be " + Type.getMethodDescriptor(result, parameters.toArray(Type[]::new));
	}

	private String callback(AnnotationNode injector) {
		boolean nothing = Type.getReturnType(method.desc).getSort() == Type.VOID;
		Type info = Type.getObjectType(nothing ? CALLBACK : CALLBACK + "Returnable");
		List<Type> full = new ArrayList<>(Arrays.asList(methodArguments));
		full.add(info);
		boolean fits = returned.getSort() == Type.VOID && !parameters.isEmpty();
		if (fits && !(parameters.size() == 1 && fits(0, info))) {
			// Locals follow the CallbackInfo where they are captured.
			boolean locals = capturesLocals(injector);
			fits = parameters.size() == full.size() || locals && parameters.size() > full.size();
			for (int i = 0; fits && i < full.size(); i++) fits = fits(i, full.get(i));
		}
		return fits ? null : wanted(full, Type.VOID_TYPE);
	}

	static boolean capturesLocals(AnnotationNode injector) {
		return !Annotations.constant(injector, "locals", "NO_CAPTURE").equals("NO_CAPTURE");
	}

	private String wrapMethod() {
		if (method.name.startsWith("<")) return "a constructor or initialiser can't be wrapped";
		List<Type> wanted = new ArrayList<>(Arrays.asList(methodArguments));
		wanted.add(OPERATION);
		return parameters.size() == wanted.size() ? expect(wanted, Type.getReturnType(method.desc))
				: wanted(wanted, Type.getReturnType(method.desc));
	}

	/** Which type Mixin gives the receiver of a call of a superclass's method isn't checked here. */
	private boolean isSuperCall(MethodInsnNode call) {
		return call.getOpcode() == Opcodes.INVOKESPECIAL && !call.owner.equals(target);
	}

	/** A call, field access or construction taken over whole, by {@code @Redirect} or {@code @WrapOperation}. */
	private String operation(AbstractInsnNode insn, boolean wrapping) {
		List<Type> fixed = new ArrayList<>();
		Type result;
		if (insn instanceof MethodInsnNode call && !call.name.equals("<init>")) {
			if (isSuperCall(call)) return null;
			if (call.getOpcode() != Opcodes.INVOKESTATIC) fixed.add(Type.getObjectType(call.owner));
			fixed.addAll(Arrays.asList(Type.getArgumentTypes(call.desc)));
			result = Type.getReturnType(call.desc);
		} else if (insn instanceof FieldInsnNode field) {
			Type value = Type.getType(field.desc);
			boolean write = field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC;
			if (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.PUTFIELD) fixed.add(Type.getObjectType(field.owner));
			if (write) fixed.add(value);
			result = write ? Type.VOID_TYPE : value;
		} else if (insn.getOpcode() == Opcodes.NEW && InjectionPoints.constructorOf(insn) != null) {
			MethodInsnNode constructor = InjectionPoints.constructorOf(insn);
			fixed.addAll(Arrays.asList(Type.getArgumentTypes(constructor.desc)));
			result = Type.getObjectType(((TypeInsnNode) insn).desc);
		} else {
			return null;
		}
		if (wrapping) fixed.add(OPERATION);
		return expect(fixed, result);
	}

	private String argument(MethodInsnNode call, int index) {
		Type[] given = Type.getArgumentTypes(call.desc);
		if (given.length == 0) return "the call " + call.name + " takes no arguments";
		if (coercedReturn || coerced.contains(true)) return null;
		if (index >= given.length) return "the call " + call.name + " has no argument " + index;
		if (index >= 0 && !given[index].equals(returned)) return "argument " + index + " of " + call.name + " is not " + returned.getClassName();
		if (index < 0) {
			long matching = Arrays.stream(given).filter(returned::equals).count();
			if (matching != 1) {
				return call.name + " takes " + (matching == 0 ? "no" : "more than one") + " argument of type " + returned.getClassName();
			}
		}
		boolean alone = parameters.size() == 1 && parameters.get(0).equals(returned);
		return alone || parameters.equals(Arrays.asList(given)) ? null
				: "the handler should take " + returned.getClassName() + " or all the arguments of " + call.name;
	}

	private String arguments(MethodInsnNode call) {
		if (Type.getArgumentTypes(call.desc).length == 0) return "the call " + call.name + " takes no arguments";
		List<Type> all = new ArrayList<>();
		all.add(ARGS);
		all.addAll(Arrays.asList(methodArguments));
		boolean fits = returned.getSort() == Type.VOID && (parameters.equals(all) || parameters.equals(List.of(ARGS)));
		return fits || coerced.contains(true) ? null : wanted(List.of(ARGS), Type.VOID_TYPE);
	}

	private String constant(AbstractInsnNode insn) {
		Type type = InjectionPoints.constantType(insn);
		if (type == null && insn.getOpcode() >= Opcodes.ICONST_M1 && insn.getOpcode() <= Opcodes.ICONST_5) type = Type.INT_TYPE;
		if (type == null && (insn.getOpcode() == Opcodes.BIPUSH || insn.getOpcode() == Opcodes.SIPUSH)) type = Type.INT_TYPE;
		// The bytes don't tell a boolean, byte, char or short constant from an int.
		boolean narrowed = Type.INT_TYPE.equals(type) && returned.getSort() >= Type.BOOLEAN && returned.getSort() < Type.INT;
		return type == null || narrowed ? null : expect(List.of(type), type);
	}

	private String expressionValue(AbstractInsnNode insn) {
		Type type;
		if (insn instanceof MethodInsnNode call) {
			if (call.name.equals("<init>")) return null;
			type = Type.getReturnType(call.desc);
			if (type.getSort() == Type.VOID) return "the call " + call.name + " returns nothing";
		} else if (insn instanceof FieldInsnNode field) {
			if (field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC) return "a field write has no value";
			type = Type.getType(field.desc);
		} else if (insn.getOpcode() == Opcodes.NEW) {
			type = Type.getObjectType(((TypeInsnNode) insn).desc);
		} else {
			type = InjectionPoints.constantType(insn);
		}
		return type == null ? null : expect(List.of(type), type);
	}

	private String returnValue(AbstractInsnNode insn) {
		if (insn.getOpcode() == Opcodes.RETURN) return "the method " + method.name + " returns nothing";
		if (insn.getOpcode() < Opcodes.IRETURN || insn.getOpcode() > Opcodes.ARETURN) return "the injection point is not a return";
		Type type = Type.getReturnType(method.desc);
		return expect(List.of(type), type);
	}

	/** {@code @WrapWithCondition}: around something that gives no value. */
	private String condition(AbstractInsnNode insn) {
		List<Type> fixed = new ArrayList<>();
		if (insn instanceof MethodInsnNode call) {
			if (isSuperCall(call)) return null;
			AbstractInsnNode next = call.getNext();
			while (next != null && next.getOpcode() < 0) next = next.getNext();
			boolean dropped = next != null && (next.getOpcode() == Opcodes.POP || next.getOpcode() == Opcodes.POP2);
			if (Type.getReturnType(call.desc).getSort() != Type.VOID && !dropped) return "the result of " + call.name + " is used";
			if (call.getOpcode() != Opcodes.INVOKESTATIC) fixed.add(Type.getObjectType(call.owner));
			fixed.addAll(Arrays.asList(Type.getArgumentTypes(call.desc)));
		} else if (insn instanceof FieldInsnNode field) {
			if (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.GETSTATIC) return "a field read can't be skipped";
			if (field.getOpcode() == Opcodes.PUTFIELD) fixed.add(Type.getObjectType(field.owner));
			fixed.add(Type.getType(field.desc));
		} else {
			return null;
		}
		return expect(fixed, Type.BOOLEAN_TYPE);
	}

	private String receiver(AbstractInsnNode insn) {
		List<Type> fixed = new ArrayList<>();
		if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC && !call.name.equals("<init>")
				&& !isSuperCall(call)) {
			fixed.add(Type.getObjectType(call.owner));
			fixed.addAll(Arrays.asList(Type.getArgumentTypes(call.desc)));
		} else if (insn instanceof FieldInsnNode field
				&& (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.PUTFIELD)) {
			fixed.add(Type.getObjectType(field.owner));
			if (field.getOpcode() == Opcodes.PUTFIELD) fixed.add(Type.getType(field.desc));
		} else {
			return null;
		}
		return expect(fixed, fixed.isEmpty() ? OBJECT : fixed.get(0));
	}
}
