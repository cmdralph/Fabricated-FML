package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

class WrittenConstructorsTest {
	private static final String NEOFORGE = "io/github/cmdralph/fabricatedfml/neoforge/written/";

	/** The game's class; it has a lambda numbered like the one below. */
	public static class Pot {
		public int size;
		public IntSupplier twice;

		public Pot(int size) {
			this.size = size;
			twice = () -> this.size * 2;
		}
	}

	abstract static class PotConstructor extends Pot {
		public PotConstructor(String size, int more) {
			super(size.length());
			twice = () -> this.size * 2 + more;
		}

		@Override
		public abstract String toString();
	}

	static class WithField extends Pot {
		int extra;

		WithField() {
			super(1);
		}
	}

	static class WithMethod extends Pot {
		WithMethod() {
			super(1);
		}

		void more() {
		}
	}

	private static byte[] bytes(Class<?> type) throws IOException {
		try (var in = type.getResourceAsStream(type.getName().substring(type.getName().lastIndexOf('.') + 1) + ".class")) {
			return in.readAllBytes();
		}
	}

	@Test
	void theSubclassBecomesAConstructorOfTheGamesClass() throws Exception {
		Map<String, byte[]> ours = new HashMap<>(Map.of(NEOFORGE + "A.class", bytes(PotConstructor.class), "other/B.class", new byte[0]));
		WrittenConstructors.convert(ours);
		String pot = Pot.class.getName().replace('.', '/');
		assertEquals(java.util.Set.of(ClassRecipes.MEMBERS + pot + ClassRecipes.SUFFIX, "other/B.class"), ours.keySet());

		ClassNode target = new ClassNode();
		new ClassReader(bytes(Pot.class)).accept(target, ClassReader.EXPAND_FRAMES);
		ClassRecipes recipes = ClassRecipes.read(ours.get(ClassRecipes.MEMBERS + pot + ClassRecipes.SUFFIX));
		assertEquals(Map.of(), new ClassPatcher(target).apply(recipes, method -> true));
		target.nestHostClass = null;
		target.innerClasses.clear();
		ClassWriter writer = new ClassWriter(0);
		target.accept(writer);
		byte[] data = writer.toByteArray();
		Class<?> loaded = new ClassLoader(getClass().getClassLoader()) {
			Class<?> define() {
				return defineClass(Pot.class.getName(), data, 0, data.length);
			}
		}.define();
		assertFalse(loaded == Pot.class);
		Object made = loaded.getConstructor(String.class, int.class).newInstance("four", 1);
		assertEquals(4, loaded.getField("size").get(made));
		assertEquals(9, ((IntSupplier) loaded.getField("twice").get(made)).getAsInt());
		assertEquals(6, ((IntSupplier) loaded.getField("twice").get(loaded.getConstructor(int.class).newInstance(3))).getAsInt());
	}

	@Test
	void thoseWrittenForForgeAreCarriedToo() throws IOException {
		String pot = Pot.class.getName().replace('.', '/');
		Map<String, byte[]> ours = new HashMap<>(Map.of("io/github/cmdralph/fabricatedfml/forge/written/A.class", bytes(PotConstructor.class),
				"io/github/cmdralph/fabricatedfml/forge/B.class", new byte[0]));
		WrittenConstructors.convert(ours);
		assertEquals(java.util.Set.of(ClassRecipes.MEMBERS + pot + ClassRecipes.SUFFIX, "io/github/cmdralph/fabricatedfml/forge/B.class"),
				ours.keySet());
	}

	@Test
	void theConstructorsJoinTheOtherMembersOfTheClass() throws IOException {
		String pot = Pot.class.getName().replace('.', '/');
		String file = ClassRecipes.MEMBERS + pot + ClassRecipes.SUFFIX;
		Map<String, byte[]> ours = new HashMap<>(Map.of(NEOFORGE + "A.class", bytes(PotConstructor.class), file,
				CompileStubsTest.type(pot, null, List.of("added"), Map.of("more()V", 0))));
		WrittenConstructors.convert(ours);
		ClassNode node = new ClassNode();
		new ClassReader(ours.get(file)).accept(node, 0);
		assertEquals(List.of("added"), node.fields.stream().map(field -> field.name).toList());
		assertEquals(List.of("<init>", "ffml$written$1", "more"), node.methods.stream().map(method -> method.name).sorted().toList());
	}

	@Test
	void aConstructorThatIsGeneratedTooFails() throws IOException {
		String pot = Pot.class.getName().replace('.', '/');
		Map<String, byte[]> ours = new HashMap<>(Map.of(NEOFORGE + "A.class", bytes(PotConstructor.class),
				ClassRecipes.MEMBERS + pot + ClassRecipes.SUFFIX, CompileStubsTest.type(pot, null, List.of(), Map.of("<init>(Ljava/lang/String;I)V", 0))));
		String message = assertThrows(IllegalStateException.class, () -> WrittenConstructors.convert(ours)).getMessage();
		assertTrue(message.contains("<init>(Ljava/lang/String;I)V is both generated and written"), message);
	}

	@Test
	void anythingElseInTheSubclassFails() throws IOException {
		for (Class<?> wrong : List.of(WithField.class, WithMethod.class)) {
			Map<String, byte[]> ours = new HashMap<>(Map.of(NEOFORGE + "A.class", bytes(wrong)));
			assertThrows(IllegalStateException.class, () -> WrittenConstructors.convert(ours));
		}
	}
}
