package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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
