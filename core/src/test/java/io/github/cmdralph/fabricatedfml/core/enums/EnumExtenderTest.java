package io.github.cmdralph.fabricatedfml.core.enums;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.CodeSizeEvaluator;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.enums.stub.Calls;
import io.github.cmdralph.fabricatedfml.core.enums.stub.EnumProxy;
import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.NetworkedEnum;

/** Changes the sample enums, loads them beside the classes that use them, and uses them. */
class EnumExtenderTest {
	static final String API = "io/github/cmdralph/fabricatedfml/core/enums/stub/";
	static final String SAMPLE = "io/github/cmdralph/fabricatedfml/core/enums/sample/";
	static final String COLOUR = SAMPLE + "Colour";
	static final String SLOT = SAMPLE + "Slot";
	static final String SOURCES = SAMPLE + "Sources";
	private static final String TEXT_NUMBER = "(Ljava/lang/String;I)V";

	@BeforeEach
	void forget() {
		Calls.LOG.clear();
	}

	static EnumEntry constants(String mod, String target, String name, String constructor, Object... values) {
		return new EnumEntry(mod, target, name, constructor, new EnumEntry.Values(Arrays.asList(values)));
	}

	static byte[] bytes(String name) {
		try (InputStream in = EnumExtenderTest.class.getResourceAsStream("/" + name + ".class")) {
			return in.readAllBytes();
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		return node;
	}

	private static byte[] extend(byte[] data, EnumEntry... entries) {
		ClassNode node = node(data);
		List<EnumEntry> sorted = new ArrayList<>(List.of(entries));
		Collections.sort(sorted);
		EnumExtender.extend(node, sorted, EnumInfo.of(node, API), API);
		EnumExtender.answer(node, API);
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		node.accept(writer);
		return writer.toByteArray();
	}

	/** Defines the sample classes itself, so that each test has them fresh. */
	private static final class Mods extends ClassLoader {
		private final Map<String, UnaryOperator<byte[]>> changes;

		Mods(Map<String, UnaryOperator<byte[]>> changes) {
			super(EnumExtenderTest.class.getClassLoader());
			this.changes = changes;
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			String internal = name.replace('.', '/');
			if (!internal.startsWith(SAMPLE)) return super.loadClass(name, resolve);
			Class<?> loaded = findLoadedClass(name);
			if (loaded != null) return loaded;
			byte[] data = changes.getOrDefault(internal, UnaryOperator.identity()).apply(bytes(internal));
			return defineClass(name, data, 0, data.length);
		}

		Class<?> named(String internal) throws ClassNotFoundException {
			return Class.forName(internal.replace('/', '.'), false, this);
		}
	}

	private static Object field(Object of, String name) throws ReflectiveOperationException {
		return of.getClass().getField(name).get(of);
	}

	private static Enum<?>[] values(Class<?> type) {
		return (Enum<?>[]) type.getEnumConstants();
	}

	private static List<String> names(Class<?> type) {
		return Arrays.stream(values(type)).map(Enum::name).toList();
	}

	private static ExtensionInfo info(Class<?> type) throws ReflectiveOperationException {
		return (ExtensionInfo) type.getMethod("getExtensionInfo").invoke(null);
	}

	private static Object source(Mods mods, String name) throws ReflectiveOperationException, ClassNotFoundException {
		return mods.named(SOURCES).getField(name).get(null);
	}

	@Test
	void addsConstantsInTheOrderOfTheirModsAndNames() throws Exception {
		Mods mods = new Mods(Map.of(COLOUR, data -> extend(data,
				constants("zeta", COLOUR, "ZETA_A", TEXT_NUMBER, "z", 30),
				constants("alpha", COLOUR, "ALPHA_B", TEXT_NUMBER, "b", 20),
				constants("alpha", COLOUR, "ALPHA_A", TEXT_NUMBER, "a", 10))));
		Class<?> colour = mods.named(COLOUR);
		assertEquals(List.of("RED", "GREEN", "ALPHA_A", "ALPHA_B", "ZETA_A"), names(colour));
		Enum<?>[] values = values(colour);
		for (int i = 0; i < values.length; i++) assertEquals(i, values[i].ordinal());
		assertEquals("b", field(values[3], "text"));
		assertEquals(20, field(values[3], "number"));
		assertSame(values[4], colour.getMethod("valueOf", String.class).invoke(null, "ZETA_A"));
		assertSame(values[2], colour.getField("ALPHA_A").get(null));
		assertArrayEquals(values, (Object[]) colour.getMethod("values").invoke(null));
		assertEquals(new ExtensionInfo(true, 2, 5, NetworkedEnum.NetworkCheck.CLIENTBOUND), info(colour));
		// A switch compiled before the constants were added takes them for its default.
		var describe = mods.named(SAMPLE + "Switches").getMethod("describe", String.class);
		assertEquals("first", describe.invoke(null, "RED"));
		assertEquals("added", describe.invoke(null, "ZETA_A"));
	}

	@Test
	void passesEveryKindOfConstant() throws Exception {
		String constructor = "(ZCBSIJFDLjava/lang/String;Ljava/lang/Object;)V";
		Mods mods = new Mods(Map.of(COLOUR, data -> extend(data, constants("alpha", COLOUR, "ALPHA_ALL", constructor, true, 'x', (byte) -2,
				(short) 300, 70000, 5_000_000_000L, 1.5f, -2.25, "words", null))));
		assertEquals("true x -2 300 70000 5000000000 1.5 -2.25 words null", field(values(mods.named(COLOUR))[2], "text"));
	}

	@Test
	void asksAProxyFieldWhenTheEnumIsInitialisedAndGivesItTheConstant() throws Exception {
		Mods mods = new Mods(Map.of(COLOUR, data -> extend(data,
				new EnumEntry("alpha", COLOUR, "ALPHA_PROXY", TEXT_NUMBER, new EnumEntry.FromField(SOURCES, "COLOUR")))));
		Class<?> colour = mods.named(COLOUR);
		assertEquals(List.of(), Calls.LOG);
		Enum<?> added = values(colour)[2];
		assertEquals(List.of("sources"), Calls.LOG);
		assertEquals("proxied", field(added, "text"));
		assertEquals(7, field(added, "number"));
		assertSame(added, ((EnumProxy<?>) source(mods, "COLOUR")).getValue());
	}

	@Test
	void asksAMethodForEachArgument() throws Exception {
		Mods mods = new Mods(Map.of(COLOUR, data -> extend(data,
				new EnumEntry("alpha", COLOUR, "ALPHA_METHOD", TEXT_NUMBER, new EnumEntry.FromMethod(SOURCES, "colour")))));
		Class<?> colour = mods.named(COLOUR);
		assertEquals(List.of(), Calls.LOG);
		Enum<?> added = values(colour)[2];
		assertEquals(List.of("sources", "0 java.lang.String", "1 int"), Calls.LOG);
		assertEquals("computed", field(added, "text"));
		assertEquals(9, field(added, "number"));
	}

	@Test
	void givesAnIndexedEnumItsOrdinalAsId() throws Exception {
		Mods mods = new Mods(Map.of(SLOT, data -> extend(data, constants("alpha", SLOT, "ALPHA_SLOT", "(ILjava/lang/String;)V", -1, "alpha:slot"))));
		Class<?> slot = mods.named(SLOT);
		assertEquals(1, field(values(slot)[1], "id"));
		assertEquals("alpha:slot", field(values(slot)[1], "key"));
		assertEquals(new ExtensionInfo(true, 1, 2, null), info(slot));
	}

	@Test
	void checksANameThatOnlyTheGameComputes() throws Exception {
		Mods mods = new Mods(Map.of(SLOT, data -> extend(data,
				new EnumEntry("other", SLOT, "OTHER_SLOT", "(ILjava/lang/String;)V", new EnumEntry.FromField(SOURCES, "SLOT")))));
		assertEquals("other:slot", field(values(mods.named(SLOT))[1], "key"));
		Mods wrong = new Mods(Map.of(SLOT, data -> extend(data,
				new EnumEntry("alpha", SLOT, "ALPHA_SLOT", "(ILjava/lang/String;)V", new EnumEntry.FromField(SOURCES, "SLOT")))));
		Class<?> slot = wrong.named(SLOT);
		Throwable failure = assertThrows(ExceptionInInitializerError.class, () -> values(slot));
		assertTrue(failure.getCause().getMessage().contains("other:slot"), failure.getCause().getMessage());
	}

	/** An enum as ECJ writes it: the array of values is made in the static initialiser. */
	private static byte[] withoutValuesMethod(byte[] data) {
		ClassNode node = node(data);
		MethodNode values = node.methods.stream().filter(method -> method.name.equals("$values")).findFirst().orElseThrow();
		MethodNode clinit = node.methods.stream().filter(method -> method.name.equals("<clinit>")).findFirst().orElseThrow();
		for (AbstractInsnNode one : clinit.instructions.toArray()) {
			if (!(one instanceof MethodInsnNode call) || !call.name.equals("$values")) continue;
			for (AbstractInsnNode copied : values.instructions.toArray()) {
				if (copied.getOpcode() >= 0 && copied.getOpcode() != Opcodes.ARETURN) clinit.instructions.insertBefore(call, copied);
			}
			clinit.instructions.remove(call);
		}
		node.methods.remove(values);
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		node.accept(writer);
		return writer.toByteArray();
	}

	@Test
	void extendsAnEnumThatMakesItsValuesInPlace() throws Exception {
		Mods mods = new Mods(Map.of(COLOUR, data -> extend(withoutValuesMethod(data), constants("alpha", COLOUR, "ALPHA_A", TEXT_NUMBER, "a", 10))));
		Class<?> colour = mods.named(COLOUR);
		assertEquals(List.of("RED", "GREEN", "ALPHA_A"), names(colour));
		assertEquals(10, field(values(colour)[2], "number"));
	}

	/** The bytes of a method as they are in the class file. */
	private static int code(byte[] data, String name) {
		CodeSizeEvaluator size = new CodeSizeEvaluator(null);
		node(data).methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow().accept(size);
		return size.getMinSize();
	}

	@Test
	void measuresTheCodeThatAConstantAdds() {
		List<EnumEntry> entries = new ArrayList<>();
		for (int i = 0; i < 300; i++) {
			entries.add(constants("alpha", COLOUR, "ALPHA_" + i, TEXT_NUMBER, "text" + i, 100_000 + i));
			entries.add(new EnumEntry("alpha", COLOUR, "ALPHA_F" + i, TEXT_NUMBER, new EnumEntry.FromField(SOURCES, "COLOUR")));
			entries.add(new EnumEntry("alpha", COLOUR, "ALPHA_M" + i, TEXT_NUMBER, new EnumEntry.FromMethod(SOURCES, "colour")));
		}
		byte[] extended = extend(bytes(COLOUR), entries.toArray(EnumEntry[]::new));
		int real = code(extended, "<clinit>") - code(bytes(COLOUR), "<clinit>");
		EnumInfo about = EnumInfo.of(node(bytes(COLOUR)), API);
		int measured = entries.stream().mapToInt(entry -> EnumExtender.size(entry, about)).sum();
		assertTrue(measured >= real && measured <= real * 13 / 10, measured + " for " + real);
	}

	@Test
	void measuresWhatThePlatformsPatchAddsToAConstant() {
		EnumPatch paths = new EnumPatch(List.of(), Map.of(), Map.of(), true, null);
		EnumInfo about = new EnumInfo(Set.of(), Set.of(), Set.of(), -1, 0, null, paths);
		List<EnumEntry> entries = new ArrayList<>();
		for (int i = 0; i < 300; i++) {
			entries.add(new EnumEntry("alpha", COLOUR, "ALPHA_F" + i, TEXT_NUMBER, new EnumEntry.FromField(SOURCES, "COLOUR")));
			entries.add(new EnumEntry("alpha", COLOUR, "ALPHA_M" + i, TEXT_NUMBER, new EnumEntry.FromMethod(SOURCES, "colour")));
		}
		ClassNode node = node(bytes(COLOUR));
		EnumExtender.extend(node, entries, about, API);
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		int real = code(writer.toByteArray(), "<clinit>") - code(bytes(COLOUR), "<clinit>");
		int measured = entries.stream().mapToInt(entry -> EnumExtender.size(entry, about)).sum();
		assertTrue(measured >= real && measured <= real * 13 / 10, measured + " for " + real);
	}

	@Test
	void refusesAClassThatIsNoEnumOfACompiler() {
		ClassNode node = node(bytes(SOURCES));
		assertThrows(IllegalStateException.class,
				() -> EnumExtender.extend(node, List.of(constants("alpha", SOURCES, "ALPHA_A", "()V")), EnumInfo.of(node, API), API));
		assertThrows(IllegalStateException.class, () -> EnumExtender.answer(node(bytes(SOURCES)), API));
	}
}
