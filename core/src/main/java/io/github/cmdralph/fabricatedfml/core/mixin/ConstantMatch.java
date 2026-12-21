package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

/** The one constant a {@code @Constant}, or {@code @At("CONSTANT")}'s arguments, asks for. */
record ConstantMatch(Object value) {
	/** Stands for {@code null}. */
	private static final Object NULL = new Object();
	private static final String[] KEYS = {"intValue", "floatValue", "longValue", "doubleValue", "stringValue", "classValue"};

	/** @return what a {@code @Constant} asks for, or {@code null} where it asks for more than one value */
	static ConstantMatch of(AnnotationNode constant) {
		if (Annotations.value(constant, "expandZeroConditions") != null) return null;
		if (Annotations.flag(constant, "nullValue")) return new ConstantMatch(NULL);
		for (String key : KEYS) {
			Object value = Annotations.value(constant, key);
			if (value != null) return new ConstantMatch(value);
		}
		return null;
	}

	/** @return what {@code args} such as {@code intValue=3} ask for, or {@code null} where that isn't one value */
	static ConstantMatch of(List<String> args) {
		if (argument(args, "expandZeroConditions") != null) return null;
		if ("true".equals(argument(args, "nullValue"))) return new ConstantMatch(NULL);
		for (String key : KEYS) {
			String text = argument(args, key);
			if (text == null) continue;
			try {
				return new ConstantMatch(switch (key) {
					case "intValue" -> Integer.valueOf(text);
					case "floatValue" -> Float.valueOf(text);
					case "longValue" -> Long.valueOf(text);
					case "doubleValue" -> Double.valueOf(text);
					case "classValue" -> Type.getObjectType(MixinClass.className(text));
					default -> text;
				});
			} catch (IllegalArgumentException e) {
				return null;
			}
		}
		return null;
	}

	/** The value of {@code key=value} among an {@code @At}'s arguments, or {@code null}. */
	static String argument(List<String> args, String key) {
		for (String arg : args) {
			if (arg.startsWith(key) && arg.length() > key.length() && arg.charAt(key.length()) == '=') {
				return arg.substring(key.length() + 1);
			}
		}
		return null;
	}

	boolean matches(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		if (opcode == Opcodes.CHECKCAST || opcode == Opcodes.INSTANCEOF) {
			return value instanceof Type type && type.getInternalName().equals(((TypeInsnNode) insn).desc);
		}
		Object loaded = loaded(insn);
		return loaded != null && value.equals(loaded);
	}

	/** The value an instruction pushes, or {@code null} where it pushes no constant. */
	private static Object loaded(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		if (opcode == Opcodes.ACONST_NULL) return NULL;
		if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
		if (opcode == Opcodes.LCONST_0 || opcode == Opcodes.LCONST_1) return (long) (opcode - Opcodes.LCONST_0);
		if (opcode >= Opcodes.FCONST_0 && opcode <= Opcodes.FCONST_2) return (float) (opcode - Opcodes.FCONST_0);
		if (opcode == Opcodes.DCONST_0 || opcode == Opcodes.DCONST_1) return (double) (opcode - Opcodes.DCONST_0);
		if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) return ((IntInsnNode) insn).operand;
		return insn instanceof LdcInsnNode ldc ? ldc.cst : null;
	}
}
