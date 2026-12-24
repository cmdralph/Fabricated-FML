package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;

class ReflectedTest {
	static class Base {
		int field_2;

		void method_1(int[] some) {
		}

		void method_3(Base other) {
		}
	}

	static final class Sub extends Base {
		@Override
		void method_3(Base other) {
		}
	}

	private static final Reflected REFLECTED = new Reflected(Names.parse("names 1\n"
			+ "c game/Base " + Type.getInternalName(Base.class) + "\n"
			+ "m m_1_ method_1\n"
			+ "m f_2_ field_2\n"
			+ "o game/Base m_3_ (Lgame/Base;)V method_3\n"
			+ "o game/Else m_3_ (Lgame/Base;)V method_4\n"));

	@Test
	void aMemberIsFoundByTheNameThatForgeModsHave() throws ReflectiveOperationException {
		assertEquals("method_1", REFLECTED.method(Base.class, "m_1_", int[].class).getName());
		assertEquals("method_1", REFLECTED.method(Base.class, "method_1", int[].class).getName());
		assertEquals("field_2", REFLECTED.field(Base.class, "f_2_").getName());
	}

	@Test
	void aNameThatMeansOtherMembersElsewhereIsToldApartByTheClassAndThoseAbove() throws ReflectiveOperationException {
		assertEquals(Sub.class, REFLECTED.method(Sub.class, "m_3_", Base.class).getDeclaringClass());
		assertEquals("method_3", REFLECTED.method(Sub.class, "m_3_", Base.class).getName());
	}

	@Test
	void whatIsNotThereIsRefusedAsByTheClassItself() {
		NoSuchMethodException method = assertThrows(NoSuchMethodException.class, () -> REFLECTED.method(Base.class, "m_9_"));
		assertTrue(method.getMessage().contains("m_9_"), method.getMessage());
		assertThrows(NoSuchFieldException.class, () -> REFLECTED.field(Base.class, "f_9_"));
		// Named by the table, but declared above and not here.
		assertThrows(NoSuchMethodException.class, () -> REFLECTED.method(Sub.class, "m_1_", int[].class));
	}
}
