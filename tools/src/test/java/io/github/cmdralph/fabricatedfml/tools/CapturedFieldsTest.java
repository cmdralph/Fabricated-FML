package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

class CapturedFieldsTest {
	private static final String MADE = "net/minecraft/Thing$1";
	/** As an obfuscated game's captured values are called, whatever its source had. */
	private static final Map<String, String> OBFUSCATED = Map.of(MADE + ".this$0", "field_1", MADE + ".val$name", "field_2", MADE + ".val$size", "field_3");

	private static final String GAME = """
			package net.minecraft;
			public class Thing {
				public int count;
				public Object make(String name, int size) {
					return new Object() {
						@Override public String toString() { return name + size + count; }
					};
				}
			}
			""";

	private static Map<String, byte[]> game() {
		return NestedClasses.rename(Fixtures.compile(Map.of("net/minecraft/Thing", GAME), Map.of()), OBFUSCATED);
	}

	private static Map<String, byte[]> aligned(String platform) {
		return NestedClasses.align(game(), Fixtures.compile(Map.of("net/minecraft/Thing", platform), Map.of()));
	}

	private static ClassNode made(Map<String, byte[]> files) {
		return NestedClasses.node(files.get(MADE + ".class"), ClassReader.SKIP_DEBUG);
	}

	/** By name, the fields of the class with their types. */
	private static Map<String, String> fields(ClassNode node) {
		Map<String, String> fields = new TreeMap<>();
		node.fields.forEach(field -> fields.put(field.name, field.desc));
		return fields;
	}

	private static List<String> uses(ClassNode node, String name) {
		List<String> uses = new ArrayList<>();
		for (MethodNode method : node.methods) {
			if (!method.name.equals(name)) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field) uses.add(field.name);
			}
		}
		return uses;
	}

	@Test
	void theyGetTheGamesNames() {
		ClassNode made = made(aligned(GAME.replace("name", "p_1_").replace("size", "p_2_")));

		assertEquals(fields(made(game())), fields(made));
		assertEquals(uses(made(game()), "<init>"), uses(made, "<init>"));
		assertEquals(uses(made(game()), "toString"), uses(made, "toString"));
	}

	@Test
	void whatIsCapturedBesidesKeepsItsName() {
		ClassNode made = made(aligned(GAME.replace("return name + size + count;", "return name + size + count + more;")
				.replace("return new Object() {", "long more = name.length();\nreturn new Object() {")));

		// Another constructor, so nothing tells which value is which.
		assertEquals(Map.of("this$0", "Lnet/minecraft/Thing;", "val$name", "Ljava/lang/String;", "val$size", "I", "val$more", "J"), fields(made));
	}

	@Test
	void aFieldThatIsNoCapturedValueKeepsItsName() {
		ClassNode made = made(aligned(GAME.replace("return new Object() {", "return new Object() {\nprivate final String text = name;")));

		assertEquals("Ljava/lang/String;", fields(made).get("text"));
	}
}
