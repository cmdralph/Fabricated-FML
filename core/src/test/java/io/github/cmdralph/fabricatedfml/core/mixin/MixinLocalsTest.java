package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.ParameterNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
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
		MixinLocals locals = new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST);
		Variable[] found = locals.at(end);
		assertTrue(found[0].is(new Variable(0, "text", "Ljava/lang/String;")));
		AnnotationNode local = new AnnotationNode("Lcom/llamalad7/mixinextras/sugar/Local;");
		local.values = List.of("name", List.of("var0"));
		assertEquals(List.of(found[0]), LocalWant.chosen(local, "Ljava/lang/String;").of(locals, found));
	}

	/** Before Mixin 0.17.0 an argument without an entry has its slot for a name where only arguments are asked for. */
	@Test
	void anArgumentWithoutAnEntryHasItsNumberForAName() {
		InsnNode first = new InsnNode(Opcodes.NOP);
		MethodNode method = new MethodNode(0, "f", "(JI)V", null, null);
		method.instructions.add(first);
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.maxLocals = 4;
		for (int level : new int[] {MixinLevel.V0_16_5, MixinLevel.V0_17_0, MixinLevel.LATEST}) {
			MixinLocals locals = new MixinLocals("game/World", method, List.of(), new Budget(), level);
			assertEquals("this", locals.called(locals.arguments()[0]));
			assertEquals("arg1", locals.called(locals.at(first)[3]), "level " + level);
			assertEquals(level < MixinLevel.V0_17_0 ? "arg3" : "arg1", locals.called(locals.arguments()[3]), "level " + level);
		}
	}

	/**
	 * From Mixin 0.17.0 an argument starts with the name its slot has in the table, whatever the type there, or else the one
	 * in the method's list of parameters; before, with a number.
	 */
	@Test
	void anArgumentStartsWithTheParametersNameFromSeventeenOn() {
		LabelNode start = new LabelNode();
		LabelNode end = new LabelNode();
		InsnNode first = new InsnNode(Opcodes.NOP);
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "(II)V", null, null);
		method.instructions.add(start);
		method.instructions.add(first);
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.instructions.add(end);
		method.localVariables.add(new LocalVariableNode("speed", "F", null, start, end, 0));
		method.parameters = List.of(new ParameterNode("width", 0), new ParameterNode("height", 0));
		method.maxLocals = 2;
		MixinLocals latest = new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.V0_17_0);
		assertEquals("speed", latest.called(latest.arguments()[0]));
		assertEquals("speed", latest.called(latest.at(first)[0]));
		assertEquals("height", latest.called(latest.arguments()[1]));
		assertEquals("height", latest.called(latest.at(first)[1]));
		MixinLocals before = new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.V0_16_5);
		assertEquals("arg0", before.called(before.arguments()[0]));
		assertEquals("arg0", before.called(before.at(first)[0]));
		assertEquals("arg1", before.called(before.at(first)[1]));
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
		assertEquals("Ljava/lang/String;", new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST).at(end)[0].desc());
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
		assertNull(new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST).at(end)[0]);
	}

	/** As a pattern {@code switch} keeps what it looks at. */
	@Test
	void whatIsCheckedForNullOnTheWayKeepsItsType() {
		assertEquals("Ljava/lang/String;", stored(new LdcInsnNode("text"), new InsnNode(Opcodes.DUP),
				new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Objects", "requireNonNull", "(Ljava/lang/Object;)Ljava/lang/Object;", false),
				new InsnNode(Opcodes.POP)));
	}

	@Test
	void anElementOfAnArrayHasTheElementsType() {
		assertEquals("Ljava/lang/String;", stored(new InsnNode(Opcodes.ICONST_1), new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/String"),
				new VarInsnNode(Opcodes.ASTORE, 1), new VarInsnNode(Opcodes.ALOAD, 1), new InsnNode(Opcodes.ICONST_0), new InsnNode(Opcodes.AALOAD)));
		assertEquals("[Ljava/lang/String;", stored(new FieldInsnNode(Opcodes.GETSTATIC, "game/World", "rows", "[[Ljava/lang/String;"),
				new IntInsnNode(Opcodes.BIPUSH, 9), new InsnNode(Opcodes.AALOAD)));
		// What the index is made of isn't followed, so neither is the array.
		assertEquals("Ljava/lang/Object;", stored(new VarInsnNode(Opcodes.ALOAD, 1), new InsnNode(Opcodes.ICONST_0), new InsnNode(Opcodes.ICONST_1),
				new InsnNode(Opcodes.IADD), new InsnNode(Opcodes.AALOAD)));
	}

	/** The type of slot 0 once what these instructions leave is stored there. */
	private static String stored(AbstractInsnNode... code) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "()V", null, null);
		for (AbstractInsnNode insn : code) method.instructions.add(insn);
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 0));
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		AbstractInsnNode end = new InsnNode(Opcodes.RETURN);
		method.instructions.add(end);
		method.maxLocals = 2;
		return new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST).at(end)[0].desc();
	}

	@Test
	void nullWhereTwoWaysMeetTakesTheOthersType() {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "f", "(Z)V", null, null);
		LabelNode other = new LabelNode(), join = new LabelNode();
		method.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
		method.instructions.add(new JumpInsnNode(Opcodes.IFEQ, other));
		method.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 1));
		method.instructions.add(new JumpInsnNode(Opcodes.GOTO, join));
		method.instructions.add(other);
		method.instructions.add(new LdcInsnNode("text"));
		method.instructions.add(new VarInsnNode(Opcodes.ASTORE, 1));
		method.instructions.add(join);
		method.instructions.add(new InsnNode(Opcodes.NOP));
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
		AbstractInsnNode end = new InsnNode(Opcodes.RETURN);
		method.instructions.add(end);
		method.maxLocals = 2;
		assertEquals("Ljava/lang/String;", new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST).at(end)[1].desc());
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
		return new MixinLocals("game/World", method, List.of(), new Budget(), MixinLevel.LATEST).at(last)[0].desc();
	}
}
