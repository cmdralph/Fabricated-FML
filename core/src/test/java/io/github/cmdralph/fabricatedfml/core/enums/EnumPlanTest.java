package io.github.cmdralph.fabricatedfml.core.enums;

import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.API;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.constants;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class EnumPlanTest {
	private static Map<String, byte[]> entries(byte[] jar) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				if (!entry.isDirectory()) files.put(entry.getName(), zip.readAllBytes());
			}
		}
		return files;
	}

	@Test
	void listsTheConstantsOfEachEnumInOrderWithAMixinForIt() throws Exception {
		EnumEntry second = constants("beta", "g/Kind", "BETA_A", "(CFLjava/lang/String;ZLjava/lang/Object;J)V", 'x', Float.POSITIVE_INFINITY, "t", true,
				null, 9_000_000_000L);
		EnumEntry first = new EnumEntry("alpha", "g/Kind", "ALPHA_A", "(I)V", new EnumEntry.FromField("m/P", "F"));
		EnumEntry other = new EnumEntry("alpha", "g/Out$Nested", "ALPHA_B", "()V", new EnumEntry.FromMethod("m/P", "get"));
		byte[] jar = EnumPlan.jar(List.of(second, other, first));
		assertArrayEquals(jar, EnumPlan.jar(List.of(first, other, second)));
		Map<String, byte[]> files = entries(jar);
		Map<String, EnumPlan.Target> targets = EnumPlan.read(new String(files.get(EnumPlan.PATH), StandardCharsets.UTF_8));
		assertEquals(Set.of("g/Kind", "g/Out$Nested"), targets.keySet());
		assertEquals(List.of(first, second), targets.get("g/Kind").entries());
		assertEquals(List.of(other), targets.get("g/Out$Nested").entries());

		for (Map.Entry<String, EnumPlan.Target> target : targets.entrySet()) {
			ClassNode mixin = new ClassNode();
			new ClassReader(files.get(EnumPlan.PACKAGE + target.getValue().mixin() + ".class")).accept(mixin, 0);
			assertEquals(EnumPlan.PACKAGE + target.getValue().mixin(), mixin.name);
			assertEquals("Lorg/spongepowered/asm/mixin/Mixin;", mixin.invisibleAnnotations.get(0).desc);
			assertEquals(List.of("value", List.of(Type.getObjectType(target.getKey()))), mixin.invisibleAnnotations.get(0).values);
		}
		assertEquals(3, files.size());
	}

	@Test
	void refusesADamagedPlan() {
		assertThrows(JsonException.class, () -> EnumPlan.read("{\"g/Kind\": {}}"));
		assertThrows(JsonException.class, () -> EnumPlan.read("{\"g/Kind\": {\"mixin\": \"A\", \"entries\": [1]}}"));
	}

	@Test
	void keepsTheTable() throws JsonException {
		EnumTable table = new EnumTable(API, Map.of("g/Kind", new EnumInfo(Set.of("B", "A"), Set.of("(Ljava/lang/String;I)V"), Set.of("(J)V"), 0, -1,
				"CLIENTBOUND"), "g/Other", new EnumInfo(Set.of(), Set.of(), Set.of(), -1, 1, null)));
		assertEquals(table, EnumTable.parse(table.write()));
		assertEquals(API + "IExtensibleEnum", table.marker());
		assertThrows(JsonException.class, () -> EnumTable.parse("{}"));
		assertThrows(JsonException.class, () -> EnumTable.parse("{\"api\": \"a/\", \"enums\": {\"g/K\": {}}}"));
	}
}
