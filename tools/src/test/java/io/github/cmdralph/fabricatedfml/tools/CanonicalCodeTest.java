package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/** What two compilations of a method may differ in and still read the same, and what they may not. */
class CanonicalCodeTest {
	/** The canonical code of {@code f} in a world with these members, its switches' tables taken from the same compilation. */
	private static List<String> read(String members) {
		Map<String, byte[]> classes = Compiled.compile(Map.of("g/Color", "package g; public enum Color { RED, GREEN, BLUE }",
				"g/World", "package g; public class World { " + members + " }"), Map.of());
		ClassNode world = node(classes.get("g/World.class"));
		MethodNode method = world.methods.stream().filter(one -> one.name.equals("f")).findFirst().orElseThrow();
		return CanonicalCode.of(world, method, name -> classes.containsKey(name + ".class") ? node(classes.get(name + ".class")) : null);
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	@Test
	void aSlotUsedAgainIsAnotherVariable() {
		String reused = "static int f(int a) { int first = Math.abs(a); a = Math.abs(first - 9); return a + first; }";
		String own = "static int f(int a) { int first = Math.abs(a); int second = Math.abs(first - 9); return second + first; }";
		assertEquals(read(reused), read(own));
		// The parameter itself is not the new value.
		assertNotEquals(read(own),
				read("static int f(int a) { int first = Math.abs(a); int second = Math.abs(first - 9); return a + first; }"));
	}

	@Test
	void aParameterThatIsGivenAValueOnSomePathsStaysTheParameter() {
		assertNotEquals(read("static int f(int a) { if (a > 0) a = 1; return a; }"),
				read("static int f(int a) { int b = 0; if (a > 0) b = 1; return b; }"));
	}

	@Test
	void theOrderThatASwitchOverAnEnumNumbersItsCasesInDoesNotCount() {
		String first = "static int f(Color c) { switch (c) { case RED: return 1; case GREEN: return 2; default: return 3; } }";
		assertEquals(read(first), read("static int f(Color c) { switch (c) { case GREEN: return 2; case RED: return 1; default: return 3; } }"));
		// The same with another switch before it in the file, which takes the first number.
		assertEquals(read(first), read("static int g(Color c) { switch (c) { case BLUE: return 1; default: return 0; } } " + first));
		assertNotEquals(read(first), read("static int f(Color c) { switch (c) { case RED: return 2; case GREEN: return 1; default: return 3; } }"));
		assertNotEquals(read(first), read("static int f(Color c) { switch (c) { case RED: return 1; case BLUE: return 2; default: return 3; } }"));
	}

	@Test
	void aCaseThatOnlyGoesWhereTheDefaultGoesIsNone() {
		String plain = "static int f(int a) { switch (a) { case 2: return 6; default: return 5; } }";
		assertEquals(read(plain), read("static int f(int a) { switch (a) { case 1: default: return 5; case 2: return 6; } }"));
		assertNotEquals(read(plain), read("static int f(int a) { switch (a) { case 1: return 6; case 2: return 6; default: return 5; } }"));
	}

	@Test
	void aJumpToAJumpGoesWhereThatOneGoes() {
		String source = "static void s() { } static void f(boolean a, boolean b, boolean c) { if (a && b && c) s(); s(); s(); s(); s(); }";
		Map<String, byte[]> classes = Compiled.compile(Map.of("g/World", "package g; public class World { " + source + " }"), Map.of());
		ClassNode world = node(classes.get("g/World.class"));
		MethodNode method = world.methods.stream().filter(one -> one.name.equals("f")).findFirst().orElseThrow();
		List<String> direct = CanonicalCode.of(world, method);
		List<JumpInsnNode> jumps = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof JumpInsnNode jump) jumps.add(jump);
		}
		// The last two jumps go to a jump at the end, which leads where they led.
		LabelNode hop = new LabelNode();
		LabelNode after = jumps.get(0).label;
		method.instructions.add(hop);
		method.instructions.add(new JumpInsnNode(Opcodes.GOTO, after));
		jumps.get(1).label = hop;
		jumps.get(2).label = hop;
		assertEquals(direct, CanonicalCode.of(world, method));
	}

	@Test
	void aLoopWithNothingInItEnds() {
		assertTrue(read("static void f() { while (true) { } }").contains("loop"));
	}
}
