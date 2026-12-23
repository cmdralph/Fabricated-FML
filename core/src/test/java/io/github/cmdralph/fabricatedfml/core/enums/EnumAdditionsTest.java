package io.github.cmdralph.fabricatedfml.core.enums;

import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.API;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.COLOUR;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SAMPLE;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SLOT;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SOURCES;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.bytes;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.constants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** The half of adding constants that runs as the game loads its classes. */
class EnumAdditionsTest {
	private static final String SHADE = SAMPLE + "Shade";
	private static final String MIXER = SAMPLE + "Mixer";
	private static final String SHADE_WITH = "(Ljava/lang/String;L" + MIXER + ";)V";

	/** As the build would read it from a platform that gave {@code Shade} a body of its own. */
	private static final EnumPatch CONCRETE = new EnumPatch(List.of(new EnumPatch.Delegate("mix", "(IJ)I", "mixer", MIXER, "apply")),
			Map.of("mixer", "L" + MIXER + ";"), Map.of("(Ljava/lang/String;ILjava/lang/String;L" + MIXER + ";)V", List.of("name", "mixer")), false, null);

	private static EnumInfo about(Set<String> constants, String constructor, int named, EnumPatch patch) {
		return new EnumInfo(constants, Set.of(constructor), Set.of(), -1, named, null, patch);
	}

	private static EnumAdditions additions(Map<String, EnumInfo> enums, EnumEntry... entries) throws Exception {
		return new EnumAdditions(EnumPlan.of(List.of(entries)).text(), new EnumTable(API, enums).write());
	}

	/** The classes as the game would see them, each changed by the additions. */
	private static final class Game extends ClassLoader {
		private final EnumAdditions additions;

		Game(EnumAdditions additions) {
			super(EnumAdditionsTest.class.getClassLoader());
			this.additions = additions;
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			String internal = name.replace('.', '/');
			if (!internal.startsWith(SAMPLE)) return super.loadClass(name, resolve);
			Class<?> loaded = findLoadedClass(name);
			if (loaded != null) return loaded;
			ClassNode node = new ClassNode();
			new ClassReader(bytes(internal)).accept(node, 0);
			additions.extend(node);
			additions.answer(node);
			ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
			node.accept(writer);
			byte[] data = writer.toByteArray();
			return defineClass(name, data, 0, data.length);
		}

		Class<?> named(String internal) throws ClassNotFoundException {
			return Class.forName(internal.replace('/', '.'), false, this);
		}
	}

	@Test
	void namesTheMixinsOfTheEnumsThatAreThere() throws Exception {
		EnumAdditions additions = additions(Map.of(), constants("alpha", "g/Server", "ALPHA_A", "()V"), constants("alpha", "g/Client", "ALPHA_B", "()V"));
		assertEquals(List.of("Target1"), additions.mixins("g/Server.class"::equals));
		assertEquals(List.of("Target0", "Target1"), additions.mixins(path -> true));
		assertEquals(List.of(), additions(Map.of()).mixins(path -> true));
		assertThrows(JsonException.class, () -> new EnumAdditions("[]", new EnumTable(API, Map.of()).write()));
		assertThrows(JsonException.class, () -> new EnumAdditions("{}", "{}"));
	}

	@Test
	void addsToAModsEnumAsItsAnnotationsSay() throws Exception {
		Game game = new Game(additions(Map.of(), constants("alpha", SLOT, "ALPHA_SLOT", "(ILjava/lang/String;)V", -1, "alpha:slot")));
		Class<?> slot = game.named(SLOT);
		Object[] values = slot.getEnumConstants();
		assertEquals(2, values.length);
		assertEquals("alpha:slot", slot.getField("key").get(values[1]));
		assertEquals(new ExtensionInfo(true, 1, 2, null), slot.getMethod("getExtensionInfo").invoke(null));
		// An enum that the plan says nothing of stays as it is.
		assertEquals(2, game.named(COLOUR).getEnumConstants().length);
	}

	@Test
	void makesAnAbstractEnumOfTheGameOneThatNewConstantsCanBeMadeOf() throws Exception {
		EnumAdditions additions = additions(Map.of(SHADE, about(Set.of("LIGHT"), "(Ljava/lang/String;ILjava/lang/String;L" + MIXER + ";)V", -1, CONCRETE)),
				new EnumEntry("alpha", SHADE, "ALPHA_DARK", SHADE_WITH, new EnumEntry.FromMethod(SOURCES, "shade")));
		Class<?> shade = new Game(additions).named(SHADE);
		assertEquals(0, shade.getModifiers() & Modifier.ABSTRACT);
		Object[] values = shade.getEnumConstants();
		assertEquals("shady", shade.getField("name").get(values[1]));
		var mix = shade.getMethod("mix", int.class, long.class);
		assertEquals(4, mix.invoke(values[0], 3, 5L));
		assertEquals(11, mix.invoke(values[1], 3, 5L));
	}

	@Test
	void refusesAPatchForAMethodThatIsNotThere() throws Exception {
		EnumPatch patch = new EnumPatch(List.of(new EnumPatch.Delegate("gone", "()V", "mixer", MIXER, "apply")), Map.of(), Map.of(), false, null);
		EnumAdditions additions = additions(Map.of(SHADE, about(Set.of("LIGHT"), "(Ljava/lang/String;I)V", -1, patch)),
				constants("alpha", SHADE, "ALPHA_A", "()V"));
		ClassNode node = new ClassNode();
		new ClassReader(bytes(SHADE)).accept(node, 0);
		assertThrows(IllegalStateException.class, () -> additions.extend(node));
	}

	@Test
	void keepsANameAsAPathWhereThePlatformDoes() throws Exception {
		EnumPatch patch = new EnumPatch(List.of(), Map.of(), Map.of(), true, null);
		String constructor = "(Ljava/lang/String;IILjava/lang/String;)V";
		Game game = new Game(additions(Map.of(SLOT, about(Set.of("HEAD"), constructor, 1, patch)),
				constants("alpha", SLOT, "ALPHA_SLOT", "(ILjava/lang/String;)V", 3, "alpha:slot"),
				new EnumEntry("other", SLOT, "OTHER_SLOT", "(ILjava/lang/String;)V", new EnumEntry.FromField(SOURCES, "SLOT"))));
		Class<?> slot = game.named(SLOT);
		Object[] values = slot.getEnumConstants();
		assertEquals("alpha/slot", slot.getField("key").get(values[1]));
		assertEquals("other/slot", slot.getField("key").get(values[2]));
	}
}
