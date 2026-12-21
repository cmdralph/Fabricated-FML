package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ClassShapesTest {
	private static final String HERE = ClassShapesTest.class.getName().replace('.', '/') + "$";
	private static final ClassBytesSource FILES = name -> {
		try (InputStream in = ClassShapesTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
			return in == null ? null : in.readAllBytes();
		}
	};

	public static class Holder {
		public final String held = "held";
	}

	/** Makes an object of its old superclass's type before and after it calls that one's constructor. */
	public static class Plain {
		public final Object made;

		public Plain() {
			this(new Object());
		}

		public Plain(Object made) {
			this.made = made == null ? new Object() : made;
		}
	}

	public sealed interface Sealed permits Only {
	}

	public static final class Only implements Sealed {
	}

	private static final class Loader extends ClassLoader {
		private Loader() {
			super(ClassShapesTest.class.getClassLoader());
		}

		private Class<?> define(byte[] data) {
			return defineClass(null, data, 0, data.length);
		}
	}

	@Test
	void theClassRunsWithItsNewSuperclass() throws Exception {
		ClassShapes shapes = new ClassShapes(Map.of(HERE + "Plain", HERE + "Holder"), Set.of());
		Object plain = new Loader().define(shapes.over(FILES).read(HERE + "Plain")).getConstructor().newInstance();
		assertEquals("held", assertInstanceOf(Holder.class, plain).held);
		assertEquals(Object.class, plain.getClass().getField("made").get(plain).getClass());
	}

	@Test
	void aSealedClassIsOpened() throws IOException {
		ClassBytesSource source = new ClassShapes(Map.of(), Set.of(HERE + "Sealed")).over(FILES);
		assertEquals(1, FILES.readNode(HERE + "Sealed", 0).permittedSubclasses.size());
		assertNull(source.readNode(HERE + "Sealed", 0).permittedSubclasses);
	}

	@Test
	void otherClassesStayAsTheyAre() throws IOException {
		byte[] data = {1, 2, 3};
		assertSame(data, new ClassShapes(Map.of("a/B", "a/C"), Set.of("a/D")).over(name -> data).read("a/E"));
		assertNull(new ClassShapes(Map.of("a/B", "a/C"), Set.of()).over(name -> null).read("a/B"));
		assertFalse(new ClassShapes(Map.of(), Set.of()).apply(FILES.readNode(HERE + "Plain", 0)));
	}

	@Test
	void theTableSurvivesBeingWritten() throws Exception {
		ClassShapes shapes = new ClassShapes(Map.of("a/B", "a/C"), Set.of("a/D"));
		assertEquals(shapes, ClassShapes.parse(shapes.write()));
	}
}
