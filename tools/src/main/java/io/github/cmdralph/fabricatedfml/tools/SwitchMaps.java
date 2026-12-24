package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Writes the table a compiler makes for switches over enums again, with only the enums asked for. One such class serves
 * every switch of a source file, so the platform's also lists what vanilla's own switches use.
 */
public final class SwitchMaps {
	private record Entry(String type, String constant, int number) {
	}

	private SwitchMaps() {
	}

	/** @param nestHost the class whose nest the table is in, or null for one of its own */
	public static byte[] only(ClassNode table, String name, Set<String> fields, String nestHost) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		writer.visit(table.version, Opcodes.ACC_SYNTHETIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		if (nestHost != null) writer.visitNestHost(nestHost);
		for (String field : new TreeSet<>(fields)) {
			writer.visitField(Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, field, "[I", null, null).visitEnd();
		}
		MethodVisitor init = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
		init.visitCode();
		for (String field : new TreeSet<>(fields)) write(init, name, field, entries(table, field));
		init.visitInsn(Opcodes.RETURN);
		init.visitMaxs(3, 0);
		init.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** The case each constant has in one of a table's fields, as {@code TYPE.CONSTANT=number}: what two tables that agree share. */
	public static Set<String> cases(ClassNode table, String field) {
		Set<String> cases = new TreeSet<>();
		entries(table, field).forEach(entry -> cases.add(entry.type() + "." + entry.constant() + "=" + entry.number()));
		return cases;
	}

	/** The constant each number of one of a table's fields stands for, as {@code TYPE.CONSTANT}. */
	static Map<Integer, String> constants(ClassNode table, String field) {
		Map<Integer, String> constants = new HashMap<>();
		entries(table, field).forEach(entry -> constants.put(entry.number(), entry.type() + "." + entry.constant()));
		return constants;
	}

	/** Each {@code map[TYPE.CONSTANT.ordinal()] = number} the table's initialiser makes for one field. */
	private static List<Entry> entries(ClassNode table, String field) {
		List<Entry> entries = new ArrayList<>();
		for (MethodNode method : table.methods) {
			if (!method.name.equals("<clinit>")) continue;
			List<AbstractInsnNode> code = new ArrayList<>();
			for (AbstractInsnNode insn : method.instructions) {
				if (insn.getOpcode() >= 0) code.add(insn);
			}
			for (int i = 0; i + 3 < code.size(); i++) {
				if (code.get(i) instanceof FieldInsnNode map && map.getOpcode() == Opcodes.GETSTATIC && map.owner.equals(table.name)
						&& map.name.equals(field) && code.get(i + 1) instanceof FieldInsnNode constant && constant.getOpcode() == Opcodes.GETSTATIC) {
					entries.add(new Entry(constant.owner, constant.name, number(code.get(i + 3))));
				}
			}
		}
		if (entries.isEmpty()) throw new IllegalStateException("No cases for " + field + " in " + table.name);
		return entries;
	}

	private static int number(AbstractInsnNode insn) {
		if (insn instanceof IntInsnNode value) return value.operand;
		if (insn instanceof LdcInsnNode ldc) return (Integer) ldc.cst;
		int number = insn.getOpcode() - Opcodes.ICONST_0;
		if (number < 0 || number > 5) throw new IllegalStateException("No case number at opcode " + insn.getOpcode());
		return number;
	}

	private static void write(MethodVisitor init, String owner, String field, List<Entry> entries) {
		String type = entries.get(0).type();
		init.visitMethodInsn(Opcodes.INVOKESTATIC, type, "values", "()[L" + type + ";", false);
		init.visitInsn(Opcodes.ARRAYLENGTH);
		init.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
		init.visitFieldInsn(Opcodes.PUTSTATIC, owner, field, "[I");
		for (Entry entry : entries) {
			Label start = new Label();
			Label end = new Label();
			Label handler = new Label();
			Label next = new Label();
			// As the compiler does: a constant the game lacks leaves its case unused.
			init.visitTryCatchBlock(start, end, handler, "java/lang/NoSuchFieldError");
			init.visitLabel(start);
			init.visitFieldInsn(Opcodes.GETSTATIC, owner, field, "[I");
			init.visitFieldInsn(Opcodes.GETSTATIC, type, entry.constant(), "L" + type + ";");
			init.visitMethodInsn(Opcodes.INVOKEVIRTUAL, type, "ordinal", "()I", false);
			init.visitLdcInsn(entry.number());
			init.visitInsn(Opcodes.IASTORE);
			init.visitLabel(end);
			init.visitJumpInsn(Opcodes.GOTO, next);
			init.visitLabel(handler);
			init.visitInsn(Opcodes.POP);
			init.visitLabel(next);
		}
	}
}
