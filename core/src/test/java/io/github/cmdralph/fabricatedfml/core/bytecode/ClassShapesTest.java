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

	@Test
	void aSealedClassIsOpened() throws IOException {
		ClassBytesSource source = new ClassShapes(Map.of(), Set.of(HERE + "Sealed"), Map.of(), Map.of()).over(FILES);
		assertEquals(1, FILES.readNode(HERE + "Sealed", 0).permittedSubclasses.size());
		assertNull(source.readNode(HERE + "Sealed", 0).permittedSubclasses);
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
		ClassShapes shapes = new ClassShapes(Map.of("a/B", "a/C"), Set.of("a/D"), Map.of("a/E", List.of("(J)V")), Map.of("a/F", List.of("a/F$New")));
		assertEquals(shapes, ClassShapes.parse(shapes.write()));
	}

	@Test
	void constructorsJoinWhatMixinsAdd() {
		ClassShapes shapes = new ClassShapes(Map.of(), Set.of(), Map.of("a/B", List.of("(J)V"), "a/C", List.of("()V")), Map.of());
		assertEquals(Map.of("a/A", List.of("x:I"), "a/B", List.of("run()V", "<init>(J)V"), "a/C", List.of("<init>()V")),
				shapes.withConstructors(Map.of("a/A", List.of("x:I"), "a/B", List.of("run()V"))));
	}

	@Test
	void namesACarrierOnlyForAClassThatGetsAConstructor() {
		ClassShapes shapes = new ClassShapes(Map.of("a/C", "a/D"), Set.of(), Map.of("a/B$In", List.of("(J)V")), Map.of());
		assertEquals(AddedConstructors.carrier("a/B$In"), shapes.carrier("a/B$In"));
		// Its mixin reshapes it too, but the runtime library has no carrier: a mod's jar must not be asked for one.
		assertNull(shapes.carrier("a/C"));
	}
}
