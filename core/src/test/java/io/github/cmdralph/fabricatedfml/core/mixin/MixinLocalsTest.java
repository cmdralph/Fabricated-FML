package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

class MixinLocalsTest {
	/**
	 * A mod may ask for such a one by the name Mixin gives it; to tell whether it is still the same variable where the table
	 * had a name for it before, it has none.
	 */
	@Test
	void whatTheVariableTableDoesNotSayIsAskedForBySlot() {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "()V", null, null);
		method.instructions.add(new LdcInsnNode("text"));
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 0));
		// Mixin's made-up entry starts behind the instruction after the store, so a later load is the first to find it.
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		AbstractInsnNode end = new InsnNode(Opcodes.RETURN);
		method.instructions.add(end);
		method.maxLocals = 1;
		MixinLocals locals = new MixinLocals("game/World", method, List.of(), new Budget());
		Variable[] found = locals.at(end);
		assertTrue(found[0].is(new Variable(0, "text", "Ljava/lang/String;")));
		AnnotationNode local = new AnnotationNode("Lcom/llamalad7/mixinextras/sugar/Local;");
		local.values = List.of("name", List.of("var0"));
		assertEquals(List.of(found[0]), LocalWant.chosen(local, "Ljava/lang/String;").of(locals, found));
	}

	/** As a {@code synchronized} block keeps what it locks. */
	@Test
	void whatIsStoredOffADuplicateHasItsType() {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "()V", null, null);
		method.instructions.add(new LdcInsnNode("text"));
		method.instructions.add(new InsnNode(Opcodes.DUP));
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 0));
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		AbstractInsnNode end = new InsnNode(Opcodes.RETURN);
		method.instructions.add(end);
		method.maxLocals = 1;
		assertEquals("Ljava/lang/String;", new MixinLocals("game/World", method, List.of(), new Budget()).at(end)[0].desc());
	}

	/** Where the made-up table says a slot holds nothing, that goes before an entry that is for somewhere else. */
	@Test
	void aStoreFindsNothingWhereTheMadeUpTableSaysSo() {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "()V", null, null);
		method.instructions.add(new LdcInsnNode("text"));
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 0));
		AbstractInsnNode end = new InsnNode(Opcodes.RETURN);
		method.instructions.add(end);
		LabelNode from = new LabelNode(), to = new LabelNode();
		method.instructions.add(from);
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(to);
		method.localVariables.add(new LocalVariableNode("late", "Ljava/lang/Integer;", null, from, to, 0));
		method.maxLocals = 1;
		assertNull(new MixinLocals("game/World", method, List.of(), new Budget()).at(end)[0]);
	}

	@Test
	void whatACatchStoresIsWhatItCatches() {
		assertEquals("Ljava/io/IOException;", caught("java/io/IOException"));
		assertEquals("Ljava/lang/Throwable;", caught((String) null));
		assertEquals("Ljava/lang/Throwable;", caught("java/io/IOException", "java/lang/RuntimeException"));
	}

	/** The type of the variable that holds what a handler for these exceptions catches. */
	private static String caught(String... types) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "()V", null, null);
		LabelNode start = new LabelNode(), end = new LabelNode(), handler = new LabelNode();
		method.instructions.add(start);
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(end);
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.instructions.add(handler);
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 0));
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		AbstractInsnNode last = new InsnNode(Opcodes.ATHROW);
		method.instructions.add(last);
		for (String type : types) method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, handler, type));
		method.maxLocals = 1;
		return new MixinLocals("game/World", method, List.of(), new Budget()).at(last)[0].desc();
	}
}
