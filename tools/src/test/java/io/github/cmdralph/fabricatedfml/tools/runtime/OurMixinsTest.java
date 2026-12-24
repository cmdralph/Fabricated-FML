package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class OurMixinsTest {
	private static final int STATIC = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;

	@Test
	void theConfigListsTheMixinsThatAreThere() throws JsonException {
		Map<String, byte[]> ours = new HashMap<>(Map.of("c.json", "{\"package\": \"p.mixin\", \"required\": true}".getBytes(StandardCharsets.UTF_8),
				"p/mixin/B.class", CompileStubsTest.type("p/mixin/B", "g/B", List.of(), Map.of()),
				"p/mixin/A.class", CompileStubsTest.type("p/mixin/A", "g/A", List.of(), Map.of()),
				"p/mixin/client/S.class", CompileStubsTest.type("p/mixin/client/S", "g/S", List.of(), Map.of()),
				"p/mixin/Helper.class", CompileStubsTest.type("p/mixin/Helper", null, List.of(), Map.of()),
				"p/Other.class", CompileStubsTest.type("p/Other", "g/A", List.of(), Map.of())));
		OurMixins.list(ours, "c.json");
		assertEquals(Map.of("package", "p.mixin", "required", true, "mixins", List.of("A", "B"), "client", List.of("client.S")),
				Json.parseObject(new String(ours.get("c.json"), StandardCharsets.UTF_8)));
	}

	@Test
	void modsMixinsMayChangeWhatOursAddForThePlatform() {
		Map<String, List<String>> byHand = Map.of("g/A", List.of("added()V", "kept:I"));
		for (Integer priority : new Integer[] {null, 1000, 1500}) {
			Map<String, byte[]> ours = Map.of("p/A.class", CompileStubsTest.type("p/A", "g/A", priority, List.of("kept"), Map.of("added()V", 0)));
			String message = assertThrows(IllegalStateException.class, () -> OurMixins.requireChangeable(byHand, ours)).getMessage();
			assertTrue(message.contains("[p/A adds g/A#added()V]"), message);
		}
		OurMixins.requireChangeable(byHand, Map.of("p/A.class", CompileStubsTest.type("p/A", "g/A", 999, List.of("kept"), Map.of("added()V", 0)),
				"p/Own.class", CompileStubsTest.type("p/Own", "g/A", List.of("kept"), Map.of("mine()V", 0)),
				"p/Other.class", CompileStubsTest.type("p/Other", "g/B", List.of(), Map.of("added()V", 0)),
				"p/Plain.class", CompileStubsTest.type("p/Plain", null, List.of(), Map.of("added()V", 0)), "a.txt", new byte[1]));
	}

	@Test
	void publicStaticMethodsOfMixinsAreMarked() {
		byte[] plain = CompileStubsTest.type("p/Plain", null, List.of(), Map.of("make()V", STATIC));
		Map<String, byte[]> ours = new HashMap<>(Map.of("p/Plain.class", plain, "p/A.class", CompileStubsTest.type("p/A", "g/A", List.of(), Map.of("make()V", STATIC))));
		OurMixins.openStatics(ours);
		assertSame(plain, ours.get("p/Plain.class"));
		ClassNode node = new ClassNode();
		new ClassReader(ours.get("p/A.class")).accept(node, 0);
		assertEquals(STATIC | Opcodes.ACC_SYNTHETIC, node.methods.get(0).access);
	}
}
