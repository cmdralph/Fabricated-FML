package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class NamesTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/Provider game/class_2
			c game/Ash game/class_3
			c game/Smoke game/class_4
			c game/Ash$Kind game/class_3$class_5
			m f_1_ field_1
			m m_2_ method_2
			m m_3_ method_3
			o game/Ash m_3_ (Lgame/Side;)V method_30
			o game/Smoke m_3_ (Lgame/Side;)V method_31
			o game/Side UP field_7
			""");

	private static final Names.Supertypes TYPES = Map.of(
			"mod/Mine", List.of("mod/Base", "game/Smoke"),
			"mod/Base", List.of("java/lang/Object", "game/Ash"),
			"mod/Round", List.of("mod/Round"))::get;

	private static List<String> above(String type) {
		List<String> types = TYPES.of(type);
		return types == null ? List.of() : types;
	}

	@Test
	void aMemberOfOneNameNeedsNoOwner() {
		assertEquals("method_2", NAMES.method("mod/Anything", "m_2_", "()V", NamesTest::above));
		assertEquals("field_1", NAMES.field("mod/Anything", "f_1_", NamesTest::above));
		assertEquals("method_2", NAMES.member("m_2_"));
		assertEquals("ofTheMod", NAMES.method("game/Side", "ofTheMod", "()V", NamesTest::above));
	}

	@Test
	void aMethodIsCalledAsTheNearestDeclarationAboveIs() {
		assertEquals("method_30", NAMES.method("game/Ash", "m_3_", "(Lgame/Side;)V", NamesTest::above));
		assertEquals("method_31", NAMES.method("game/Smoke", "m_3_", "(Lgame/Side;)V", NamesTest::above));
		// The superclass's interfaces come before the class's own.
		assertEquals("method_30", NAMES.method("mod/Mine", "m_3_", "(Lgame/Side;)V", NamesTest::above));
	}

	@Test
	void anOverrideWithADescriptorOfItsOwnIsCalledAsTheGenericMethod() {
		assertEquals("method_3", NAMES.method("mod/Mine", "m_3_", "(Lmod/Option;)V", NamesTest::above));
		assertEquals("method_3", NAMES.method("mod/Unknown", "m_3_", "(Lgame/Side;)V", NamesTest::above));
		assertEquals("method_3", NAMES.method("mod/Round", "m_3_", "(Lgame/Side;)V", NamesTest::above));
	}

	@Test
	void aNameThatOnlyOneClassGivesIsLeftElsewhere() {
		assertEquals("field_7", NAMES.field("game/Side", "UP", NamesTest::above));
		assertEquals("UP", NAMES.field("mod/Mine", "UP", NamesTest::above));
	}

	@Test
	void whoeverDoesNotSayTheOwnerLearnsAllNames() {
		assertEquals(Set.of("method_30", "method_31"), NAMES.candidates("m_3_", "(Lgame/Side;)V"));
		assertEquals(Set.of("method_2"), NAMES.candidates("m_2_", "()V"));
		assertEquals(Set.of("field_1"), NAMES.candidates("f_1_", null));
	}

	@Test
	void aMethodNamedWithoutItsWholeDescriptorTakesTheNearestRow() {
		assertEquals("method_30", NAMES.methodStarting("game/Ash", "m_3_", "", NamesTest::above));
		assertEquals("method_31", NAMES.methodStarting("game/Smoke", "m_3_", "(Lgame/Side;)", NamesTest::above));
		assertEquals("method_30", NAMES.methodStarting("mod/Mine", "m_3_", "", NamesTest::above));
		assertEquals("method_3", NAMES.methodStarting("game/Smoke", "m_3_", "(I)", NamesTest::above));
		assertEquals("method_2", NAMES.methodStarting("game/Smoke", "m_2_", "", NamesTest::above));
		assertEquals("ofTheMod", NAMES.methodStarting("game/Smoke", "ofTheMod", "", NamesTest::above));
	}

	@Test
	void ofTwoMethodsOfOneNameInAClassTheFirstIsMeant() {
		Names names = Names.parse("""
				names 1
				m m_1_ method_1
				o game/Box m_1_ (I)V method_10
				o game/Box m_1_ (J)V method_11
				""");
		assertEquals("method_10", names.methodStarting("game/Box", "m_1_", "", type -> List.of()));
		assertEquals("method_11", names.methodStarting("game/Box", "m_1_", "(J)", type -> List.of()));
	}

	/** As the table lists a name that stands for several: every declaration of it, with the bridges marked. */
	private static final Names SEVERAL = Names.parse("""
			names 1
			m m_1_ method_1
			b game/Renderer m_1_ (Lgame/Entity;)V method_1
			o game/Renderer m_1_ (Lgame/Player;)V method_9
			o game/Cow m_1_ (Lgame/Cow;)Lgame/Entity; method_20
			b game/Cow m_1_ (Lgame/Cow;)Lgame/Object; method_1
			o game/Plain m_1_ (Lgame/Entity;)V method_1
			b game/Bridged m_1_ (Lgame/Entity;)V method_1
			""");
	private static final Names.Supertypes DECLARING = type -> switch (type) {
		case "game/Plain", "game/Bridged" -> List.of("game/Renderer");
		case "mod/Below" -> List.of("game/Cow");
		default -> List.<String>of();
	};

	@Test
	void ofTheMethodsThatAClassDeclaresTheOneThatIsNoBridgeIsMeant() {
		assertEquals("method_9", SEVERAL.methodStarting("game/Renderer", "m_1_", "", DECLARING));
		assertEquals("method_20", SEVERAL.methodStarting("mod/Below", "m_1_", "(Lgame/Cow;)", DECLARING));
		assertEquals("method_1", SEVERAL.method("game/Renderer", "m_1_", "(Lgame/Entity;)V", DECLARING));
	}

	@Test
	void theNearestClassThatDeclaresTheNameDecidesEvenWhereItKeepsTheUsualOne() {
		assertEquals("method_1", SEVERAL.methodStarting("game/Plain", "m_1_", "", DECLARING));
		assertEquals("method_1", SEVERAL.methodStarting("game/Bridged", "m_1_", "", DECLARING));
		assertEquals(Set.of("method_1"), SEVERAL.candidates("m_1_", "(Lgame/Entity;)V"));
	}

	@Test
	void classesAreRenamedInDescriptors() {
		assertEquals("([Lgame/class_1;ILmod/L;)Lgame/class_3$class_5;", NAMES.descriptor("([Lgame/Side;ILmod/L;)Lgame/Ash$Kind;"));
		assertThrows(IllegalArgumentException.class, () -> NAMES.descriptor("(Lgame/Side"));
		assertTrue(NAMES.isGame("game/Side"));
		assertFalse(NAMES.isGame("game/class_1"));
	}

	@Test
	void theTableTellsTheWayBackAndWhatOnlyTheClientHas() {
		Names names = Names.parse("names 1\nc game/Screen game/class_9\nx game/class_9\n");
		assertEquals("game/Screen", names.original("game/class_9"));
		assertEquals("mod/Own", names.original("mod/Own"));
		assertEquals(Set.of("game/class_9"), names.clientClasses());
		assertThrows(IllegalArgumentException.class, () -> Names.parse("names 1\nc game/A game/class_1\nc game/B game/class_1\n"));
	}

	@Test
	void anotherKindOfTextIsNoTable() {
		for (String text : List.of("", "names 2\n", "names 1\nc one", "names 1\nx a b\n", "names 1\nm m_1_ a\nm m_1_ b\n", "names 1\no a b c d e\n")) {
			assertThrows(IllegalArgumentException.class, () -> Names.parse(text), text);
		}
	}

	@Test
	void aLongLineOfSuperclassesEndsTheSearch() {
		Names.Supertypes endless = type -> type.length() > 100_000 ? List.of() : List.of(type + "aaaaaaaaaa");
		assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertEquals("method_3", NAMES.method("mod/A", "m_3_", "(Lgame/Side;)V", endless)));
	}
}
