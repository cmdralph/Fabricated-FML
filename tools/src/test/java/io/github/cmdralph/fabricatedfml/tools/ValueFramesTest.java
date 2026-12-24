package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** The frames of a game that was made to run, given back what code put into a method reads. */
class ValueFramesTest {
	private static FrameNode frame(MethodNode method, Object... locals) {
		FrameNode frame = new FrameNode(Opcodes.F_NEW, locals.length, locals, 0, new Object[0]);
		method.instructions.add(frame);
		return frame;
	}

	private static MethodNode method(String name, String desc, int access) {
		return new MethodNode(access, name, desc, null, null);
	}

	private static List<Object> locals(FrameNode frame) {
		return new ArrayList<>(frame.local);
	}

	@Test
	void theObjectAndTheParametersThatAreReadAreThereAgain() {
		MethodNode constructor = method("<init>", "(JLjava/lang/String;I)V", Opcodes.ACC_PUBLIC);
		FrameNode early = frame(constructor, Opcodes.TOP);
		constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V"));
		FrameNode dropped = frame(constructor, Opcodes.TOP, Opcodes.TOP, Opcodes.TOP);
		FrameNode kept = frame(constructor, "a/Sample", Opcodes.LONG, "java/lang/Object");
		AbstractInsnNode last = new InsnNode(Opcodes.RETURN);
		constructor.instructions.add(last);
		FrameNode behind = frame(constructor, Opcodes.TOP);

		ValueFrames.keep("a/Sample", constructor, Set.of(0, 1, 3, 4), last);

		// Before the other constructor has run, the object is not the class's.
		assertEquals(Arrays.asList(Opcodes.TOP, Opcodes.LONG, "java/lang/String", Opcodes.INTEGER), locals(early));
		assertEquals(Arrays.asList("a/Sample", Opcodes.LONG, "java/lang/String", Opcodes.INTEGER), locals(dropped));
		assertEquals(Arrays.asList("a/Sample", Opcodes.LONG, "java/lang/Object", Opcodes.INTEGER), locals(kept));
		assertEquals(Arrays.asList(Opcodes.TOP), locals(behind));
	}

	@Test
	void aSlotThatTheMethodIsGivenNothingInFails() {
		MethodNode method = method("run", "(D)V", Opcodes.ACC_STATIC);
		frame(method, Opcodes.TOP);
		AbstractInsnNode last = new InsnNode(Opcodes.RETURN);
		method.instructions.add(last);

		assertThrows(IllegalStateException.class, () -> ValueFrames.keep("a/Sample", method, Set.of(1), last));
	}
}
