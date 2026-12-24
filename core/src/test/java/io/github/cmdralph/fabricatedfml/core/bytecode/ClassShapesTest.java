package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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

	/** As the game's enums whose constants each have a body, once every method has one. */
	public abstract static class Bare {
	}

	public abstract static class Unfinished {
		public abstract void run();
	}

	public static class Old {
		public final long given;

		public Old(long given, int more) {
			this.given = given + more;
		}
	}

	/** A new superclass that takes what the old one's constructor doesn't: the class itself and a name. */
	public static class Picky extends Old {
		public final String asked;

		public Picky(Class<?> kind, String name, Object nothing, boolean extendable) {
			super(0, 0);
			asked = kind.getName() + " " + name + " " + nothing + " " + extendable;
		}
	}

	public static class Thing extends Old {
		public final int counted;

		public Thing(long size, String name) {
			super(size, name.length());
			counted = name.length();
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
		ClassShapes shapes = new ClassShapes(Map.of(HERE + "Plain", HERE + "Holder"), Set.of(), Map.of(), Map.of());
		Object plain = new Loader().define(shapes.over(FILES).read(HERE + "Plain")).getConstructor().newInstance();
		assertEquals("held", assertInstanceOf(Holder.class, plain).held);
		assertEquals(Object.class, plain.getClass().getField("made").get(plain).getClass());
	}

	/** Where the hooks that call the new superclass's constructor aren't there, the game's constructor still has to run. */
	@Test
	void aConstructorOfTheGamesCallsOneThatTheNewSuperclassHas() throws Exception {
		List<String> call = List.of("(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Object;Z)V", "L" + HERE + "Thing;", "3", "null", "=1");
		ClassShapes shapes = new ClassShapes(Map.of(HERE + "Thing", HERE + "Picky"), Set.of(), Set.of(),
				Map.of(HERE + "Thing", Map.of("<init>(JLjava/lang/String;)V", call)), Map.of(), Map.of());
		Object thing = new Loader().define(shapes.over(FILES).read(HERE + "Thing")).getConstructor(long.class, String.class).newInstance(5L, "ox");
		assertEquals((HERE + "Thing").replace('/', '.') + " ox null true", assertInstanceOf(Picky.class, thing).asked);
		// What comes after the call runs as before; the old superclass gets what the new one gives it.
		assertEquals(2, thing.getClass().getField("counted").get(thing));
		assertEquals(shapes, ClassShapes.parse(shapes.write()));
	}

	@Test
	void aSealedClassIsOpened() throws IOException {
		ClassBytesSource source = new ClassShapes(Map.of(), Set.of(HERE + "Sealed"), Map.of(), Map.of()).over(FILES);
		assertEquals(1, FILES.readNode(HERE + "Sealed", 0).permittedSubclasses.size());
		assertNull(source.readNode(HERE + "Sealed", 0).permittedSubclasses);
	}

	@Test
	void aClassThatThePlatformMakesConcreteCanBeCreated() throws Exception {
		ClassShapes shapes = new ClassShapes(Map.of(), Set.of(), Set.of(HERE + "Bare", HERE + "Unfinished"), Map.of(), Map.of(), Map.of());
		assertEquals((HERE + "Bare").replace('/', '.'),
				new Loader().define(shapes.over(FILES).read(HERE + "Bare")).getConstructor().newInstance().getClass().getName());
		// One with a method that nothing gave a body stays as it is, as where the additions can't be applied.
		assertEquals(Opcodes.ACC_ABSTRACT, shapes.over(FILES).readNode(HERE + "Unfinished", 0).access & Opcodes.ACC_ABSTRACT);
	}

	@Test
	void aNewNestedClassAndItsOuterClassUseEachOthersPrivateMembers() throws Exception {
		String outer = "t/Outer";
		ClassWriter host = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		host.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, outer, null, "java/lang/Object", null);
		MethodVisitor make = host.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()Ljava/lang/Object;", null, null);
		make.visitCode();
		make.visitTypeInsn(Opcodes.NEW, outer + "$New");
		make.visitInsn(Opcodes.DUP);
		make.visitMethodInsn(Opcodes.INVOKESPECIAL, outer + "$New", "<init>", "()V", false);
		make.visitInsn(Opcodes.ARETURN);
		make.visitMaxs(0, 0);
		make.visitEnd();
		host.visitEnd();
		ClassWriter member = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		member.visit(Opcodes.V17, 0, outer + "$New", null, "java/lang/Object", null);
		member.visitNestHost(outer);
		MethodVisitor constructor = member.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
		constructor.visitCode();
		constructor.visitVarInsn(Opcodes.ALOAD, 0);
		constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		constructor.visitInsn(Opcodes.RETURN);
		constructor.visitMaxs(0, 0);
		constructor.visitEnd();
		member.visitEnd();

		ClassShapes shapes = new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of(outer, List.of(outer + "$New")));
		Loader before = new Loader();
		before.define(member.toByteArray());
		Class<?> alone = before.define(host.toByteArray());
		assertInstanceOf(IllegalAccessError.class, assertThrows(InvocationTargetException.class, () -> alone.getMethod("make").invoke(null)).getCause());
		Loader after = new Loader();
		after.define(member.toByteArray());
		Object made = after.define(shapes.over(name -> host.toByteArray()).read(outer)).getMethod("make").invoke(null);
		assertEquals(outer.replace('/', '.') + "$New", made.getClass().getName());
	}

	@Test
	void otherClassesStayAsTheyAre() throws IOException {
		byte[] data = {1, 2, 3};
		assertSame(data, new ClassShapes(Map.of("a/B", "a/C"), Set.of("a/D"), Map.of(), Map.of()).over(name -> data).read("a/E"));
		assertNull(new ClassShapes(Map.of("a/B", "a/C"), Set.of(), Map.of(), Map.of()).over(name -> null).read("a/B"));
		assertFalse(new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()).apply(FILES.readNode(HERE + "Plain", 0)));
	}

	@Test
	void theTableSurvivesBeingWritten() throws Exception {
		ClassShapes shapes = new ClassShapes(Map.of("a/B", "a/C"), Set.of("a/D"), Set.of("a/G"), Map.of(), Map.of("a/E", List.of("(J)V")),
				Map.of("a/F", List.of("a/F$New")));
		assertEquals(shapes, ClassShapes.parse(shapes.write()));
	}

	@Test
	void constructorsJoinWhatMixinsAdd() {
		ClassShapes shapes = new ClassShapes(Map.of(), Set.of(), Map.of("a/B", List.of("(J)V"), "a/C", List.of("()V")), Map.of());
		assertEquals(Map.of("a/A", List.of("x:I"), "a/B", List.of("run()V", "<init>(J)V"), "a/C", List.of("<init>()V")),
				shapes.withConstructors(Map.of("a/A", List.of("x:I"), "a/B", List.of("run()V"))));
	}
}
