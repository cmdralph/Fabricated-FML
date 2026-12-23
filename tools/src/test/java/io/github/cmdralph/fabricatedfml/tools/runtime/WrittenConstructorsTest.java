package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;

class WrittenConstructorsTest {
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
		Map<String, byte[]> ours = new HashMap<>(Map.of(WrittenConstructors.PACKAGE + "A.class", bytes(PotConstructor.class), "other/B.class", new byte[0]));
		WrittenConstructors.convert(ours);
		String pot = Pot.class.getName().replace('.', '/');
		assertEquals(java.util.Set.of(AddedConstructors.carrier(pot) + ".class", "other/B.class"), ours.keySet());

		ClassNode target = new ClassNode();
		new ClassReader(bytes(Pot.class)).accept(target, 0);
		ClassNode carrier = new ClassNode();
		new ClassReader(ours.get(AddedConstructors.carrier(pot) + ".class")).accept(carrier, 0);
		AddedConstructors.add(target, carrier);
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
	void anythingElseInTheSubclassFails() throws IOException {
		for (Class<?> wrong : List.of(WithField.class, WithMethod.class)) {
			Map<String, byte[]> ours = new HashMap<>(Map.of(WrittenConstructors.PACKAGE + "A.class", bytes(wrong)));
			assertThrows(IllegalStateException.class, () -> WrittenConstructors.convert(ours));
		}
	}
}
