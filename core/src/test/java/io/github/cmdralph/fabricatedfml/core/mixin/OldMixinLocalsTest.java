package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/** Each as {@code Locals.getLocalsAt} of Mixin 0.17.5 answers for it at the compatibility level 0.9.2. */
class OldMixinLocalsTest {
	private final LabelNode start = new LabelNode();
	private final LabelNode end = new LabelNode();

	/** A table that has each variable over the whole method, so that only the walk says what is there. */
	private void table(MethodNode method, String... descs) {
		method.instructions.insert(start);
		method.instructions.add(end);
		for (int slot = 0; slot < descs.length; slot++) {
			if (descs[slot] == null) continue;
			method.localVariables.add(new LocalVariableNode("v" + slot, descs[slot], null, start, end, slot));
		}
		method.maxLocals = Math.max(method.maxLocals, descs.length);
	}

	private static MethodNode method(int access, String desc, AbstractInsnNode... code) {
		MethodNode method = new MethodNode(access, "f", desc, null, null);
		for (AbstractInsnNode insn : code) method.instructions.add(insn);
		return method;
	}

	private static FrameNode full(Object... locals) {
		return new FrameNode(Opcodes.F_FULL, locals.length, locals, 0, new Object[0]);
	}

	private static MixinLocals walk(MethodNode method, int level) {
		List<FrameNode> frames = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FrameNode frame) frames.add(frame);
		}
		return new MixinLocals("game/World", method, frames, new Budget(), level);
	}

	@Test
	void aVariableThatAFrameDropsIsGoneAtOnce() {
		FrameNode frame = full("game/World");
		InsnNode after = new InsnNode(Opcodes.RETURN);
		MethodNode method = method(0, "()V", new LdcInsnNode("text"), new VarInsnNode(Opcodes.ASTORE, 1), new InsnNode(Opcodes.NOP), frame, after);
		table(method, "Lgame/World;", "Ljava/lang/String;");
		assertNull(walk(method, MixinLevel.OLDEST).at(frame)[1]);
		assertNotNull(walk(method, MixinLevel.LATEST).at(frame)[1], "the newer rules keep it for an instruction");
	}

	/** An odd way: an empty frame says that the size is none, and then nothing past it is dropped. */
	@Test
	void anEmptyFrameDropsNothingWhereThereAreNoArguments() {
		InsnNode after = new InsnNode(Opcodes.RETURN);
		MethodNode method = method(Opcodes.ACC_STATIC, "()V", new LdcInsnNode("text"), new VarInsnNode(Opcodes.ASTORE, 0),
				new InsnNode(Opcodes.NOP), full(), new InsnNode(Opcodes.NOP), after);
		table(method, "Ljava/lang/String;");
		assertNotNull(walk(method, MixinLevel.OLDEST).at(after)[0]);
	}

	@Test
	void theSecondSlotOfALongKeepsWhatItHad() {
		InsnNode after = new InsnNode(Opcodes.RETURN);
		MethodNode method = method(Opcodes.ACC_STATIC, "()V", new InsnNode(Opcodes.ICONST_0), new VarInsnNode(Opcodes.ISTORE, 1),
				new InsnNode(Opcodes.LCONST_0), new VarInsnNode(Opcodes.LSTORE, 0), after);
		table(method, "J", "I");
		assertEquals("I", walk(method, MixinLevel.OLDEST).at(after)[1].desc());
		assertNull(walk(method, MixinLevel.LATEST).at(after)[1]);
	}

	@Test
	void anArgumentHasItsNumberForANameUntilItIsLookedUp() {
		InsnNode first = new InsnNode(Opcodes.NOP);
		FrameNode frame = full("game/World", Opcodes.INTEGER);
		MethodNode method = method(0, "(I)V", first, frame, new InsnNode(Opcodes.RETURN));
		table(method, "Lgame/World;", "I");
		MixinLocals old = walk(method, MixinLevel.OLDEST);
		assertEquals("this", old.called(old.at(first)[0]));
		assertEquals("arg0", old.called(old.at(first)[1]));
		assertEquals("v1", old.called(old.at(frame)[1]));
		assertEquals("arg1", old.called(old.arguments()[1]), "asked for the arguments only, it goes by its slot");
		assertEquals("v1", walk(method, MixinLevel.LATEST).called(walk(method, MixinLevel.LATEST).at(first)[1]));

		AnnotationNode named = new AnnotationNode("Lcom/llamalad7/mixinextras/sugar/Local;");
		named.values = List.of("name", List.of("arg0"));
		Variable[] found = old.at(first);
		assertEquals(List.of(found[1]), LocalWant.chosen(named, "I").of(old, found));
	}

	/** The newer walk stops at a frame; the older goes past a label and a line to what follows, a frame too. */
	@Test
	void whatIsAskedAtALabelIsAskedAtTheFrameBehindIt() {
		LabelNode label = new LabelNode();
		MethodNode method = method(0, "()V", new LdcInsnNode("text"), new VarInsnNode(Opcodes.ASTORE, 1), new InsnNode(Opcodes.NOP), label,
				full("game/World"), new InsnNode(Opcodes.RETURN));
		table(method, "Lgame/World;", "Ljava/lang/String;");
		assertNull(walk(method, MixinLevel.OLDEST).at(label)[1]);
		assertNotNull(walk(method, MixinLevel.LATEST).at(label)[1]);
	}
}
