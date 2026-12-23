package io.github.cmdralph.fabricatedfml.core.enums;

import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.API;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.COLOUR;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SAMPLE;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SLOT;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SOURCES;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.constants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

class EnumChecksTest {
	private static final String TEXT_NUMBER = "(Ljava/lang/String;I)V";
	/** An enum of the game, as the table knows it; the class itself says nothing. */
	private static final String GAME = "g/Kind";

	private final ClassIndex world = new ClassIndex(name -> {
		try (InputStream in = EnumChecksTest.class.getResourceAsStream("/" + name + ".class")) {
			return in == null ? null : in.readAllBytes();
		}
	});
	private final EnumTable table = new EnumTable(API, Map.of(GAME, new EnumInfo(Set.of("FIRST"), Set.of("(Ljava/lang/String;ILjava/lang/String;I)V"),
			Set.of("(Ljava/lang/String;I)V"), -1, 0, null, EnumPatch.NONE)));

	private List<String> problems(EnumEntry... entries) {
		List<String> problems = new ArrayList<>();
		new EnumChecks(table, world).check(List.of(entries), problems::add);
		return problems;
	}

	private static EnumEntry fromField(String target, String constructor, String owner, String field) {
		return new EnumEntry("alpha", target, "ALPHA_A", constructor, new EnumEntry.FromField(owner, field));
	}

	private static EnumEntry fromMethod(String owner, String method) {
		return new EnumEntry("alpha", COLOUR, "ALPHA_A", TEXT_NUMBER, new EnumEntry.FromMethod(owner, method));
	}

	@Test
	void takesWhatThePlatformWouldTake() {
		assertEquals(List.of(), problems(constants("alpha", COLOUR, "ALPHA_B", TEXT_NUMBER, "a", 1),
				constants("alpha", SLOT, "ALPHA_S", "(ILjava/lang/String;)V", -1, "alpha:s"),
				constants("alpha", GAME, "ALPHA_K", TEXT_NUMBER, "alpha:k", 3)));
		assertEquals(List.of(), problems(fromField(COLOUR, TEXT_NUMBER, SOURCES, "COLOUR")));
		assertEquals(List.of(), problems(fromMethod(SOURCES, "colour")));
	}

	@Test
	void refusesOneNameTwiceInOneJar() {
		assertEquals(List.of("Found duplicate field ALPHA_A for enum " + COLOUR + ", provided by mods alpha and alpha"),
				problems(fromMethod(SOURCES, "colour"), fromMethod(SOURCES, "colour")));
	}

	@Test
	void refusesAnAbstractEnumOfAMod() {
		String shade = SAMPLE + "Shade";
		assertEquals(List.of("no constant can be added to " + shade.replace('/', '.') + ": it is abstract"),
				problems(constants("alpha", shade, "ALPHA_A", "(Ljava/lang/String;)V", "a")));
	}

	@Test
	void refusesAnEnumWhoseAnnotationsNoConstantCanMeet() {
		String muddled = SAMPLE + "Muddled";
		assertEquals(List.of("ID and name parameter cannot have the same index on enum " + muddled.replace('/', '.')),
				problems(constants("alpha", muddled, "ALPHA_A", "(I)V", -1)));
		String mistyped = SAMPLE + "Mistyped";
		String where = " in parameters for field ALPHA_A in enum " + mistyped + ", specified by mod alpha";
		assertEquals(List.of("Expected String at index 0" + where, "Expected int at index 1" + where),
				problems(fromField(mistyped, "(IJ)V", SOURCES, "COLOUR")));
	}

	@Test
	void ignoresAnEnumThatIsNotThere() {
		assertEquals(List.of(), problems(constants("alpha", "other/mod/Missing", "ALPHA_A", "()V")));
	}

	@Test
	void refusesWhatCannotBeExtended() {
		assertEquals(List.of("Tried to extend non-enum class or non-extensible enum: " + SOURCES.replace('/', '.')),
				problems(constants("alpha", SOURCES, "ALPHA_A", "()V")));
		assertEquals(List.of("Tried to extend non-enum class or non-extensible enum: java.math.RoundingMode"),
				problems(constants("alpha", "java/math/RoundingMode", "ALPHA_A", "()V")));
	}

	@Test
	void refusesAConstructorThatIsNotThereOrReserved() {
		String where = " for field ALPHA_A in enum " + COLOUR + ", specified by mod alpha";
		assertEquals(List.of("Invalid, non-existant or disallowed constructor '(J)V'" + where), problems(constants("alpha", COLOUR, "ALPHA_A", "(J)V", 1L)));
		assertEquals(List.of("Invalid, non-existant or disallowed constructor '(I)V'" + where), problems(constants("alpha", COLOUR, "ALPHA_A", "(I)V", 1)));
		assertEquals(List.of("it uses a constructor that the platform adds to g/Kind and Fabricated-FML doesn't add yet: ()V"),
				problems(constants("alpha", GAME, "ALPHA_A", "()V")));
	}

	@Test
	void refusesANameThatIsTaken() {
		assertEquals(List.of("The enum g/Kind already has a field FIRST, which mod f would add"),
				problems(constants("f", GAME, "FIRST", TEXT_NUMBER, "f:first", 1)));
		assertTrue(problems(constants("r", COLOUR, "RED", TEXT_NUMBER, "a", 1)).get(0).contains("already has a field RED"));
	}

	@Test
	void checksTheIdAndTheName() {
		String where = " for field ALPHA_S in enum " + SLOT + ", specified by mod alpha";
		assertEquals(List.of("Expected -1 as ID parameter at index 0 in parameters" + where),
				problems(constants("alpha", SLOT, "ALPHA_S", "(ILjava/lang/String;)V", 4, "alpha:s")));
		assertEquals(List.of("Expected String at index 1 in parameters" + where),
				problems(constants("alpha", SLOT, "ALPHA_S", "(ILjava/lang/String;)V", -1, null)));
		assertEquals(List.of("Name parameter must be prefixed by mod ID: 'beta:s' provided by mod 'alpha'"),
				problems(constants("alpha", SLOT, "ALPHA_S", "(ILjava/lang/String;)V", -1, "beta:s")));
	}

	@Test
	void looksForTheSourceOfTheArguments() {
		String where = " for field ALPHA_A in enum " + COLOUR + ", specified by mod alpha";
		String sources = SOURCES.replace('/', '.');
		assertEquals(List.of("Parameter source m.Missing.F" + where + ", isn't there: there is no such class"),
				problems(fromField(COLOUR, TEXT_NUMBER, "m/Missing", "F")));
		assertEquals(List.of("Parameter source " + sources + ".NONE" + where + ", isn't there: there is no such EnumProxy field"),
				problems(fromField(COLOUR, TEXT_NUMBER, SOURCES, "NONE")));
		assertEquals(List.of("Parameter source " + sources + ".none" + where + ", isn't there: there is no such method"),
				problems(fromMethod(SOURCES, "none")));
		// The platform calls the method from the enum, and the JVM lets it do so for a static method of a class only.
		assertEquals(List.of("Parameter source java.lang.Comparable.compareTo" + where + ", isn't there: there is no such method"),
				problems(fromMethod("java/lang/Comparable", "compareTo")));
		assertEquals(List.of("Parameter source " + Unfit.NAME.replace('/', '.') + ".instance" + where + ", isn't static"),
				problems(fromMethod(Unfit.NAME, "instance")));
		assertEquals(List.of("Parameter source " + Unfit.NAME.replace('/', '.') + ".hidden" + where + ", can't be reached from the enum"),
				problems(fromMethod(Unfit.NAME, "hidden")));
		assertEquals(List.of("Parameter source " + Unfit.Face.NAME.replace('/', '.') + ".get" + where
				+ ", is in an interface, where the platform can't call it"), problems(fromMethod(Unfit.Face.NAME, "get")));
	}

	/** Sources that can't serve. */
	public static class Unfit {
		static final String NAME = "io/github/cmdralph/fabricatedfml/core/enums/EnumChecksTest$Unfit";

		public Object instance(int index, Class<?> type) {
			return null;
		}

		private static Object hidden(int index, Class<?> type) {
			return null;
		}

		public interface Face {
			String NAME = Unfit.NAME + "$Face";

			static Object get(int index, Class<?> type) {
				return null;
			}
		}
	}

	@Test
	void leavesOutModsThatTakeOneName() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		mods.put("abc", List.of(constants("abc", GAME, "ABC_X", "()V")));
		mods.put("fine", List.of(constants("fine", GAME, "FINE_X", "()V"), constants("fine", COLOUR, "ABC_X", "()V")));
		mods.put("ab", List.of(constants("ab", GAME, "ABC_X", "()V")));
		String reason = "Found duplicate field ABC_X for enum g/Kind, provided by mods ab and abc";
		assertEquals(Map.of("abc", reason, "ab", reason), EnumChecks.clashes(mods));
	}

	@Test
	void leavesOutTheModThatWouldFillTheMethodBeyondWhatItCanHold() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		for (String mod : List.of("a", "b", "c")) {
			List<EnumEntry> entries = new ArrayList<>();
			for (int i = 0; i < 100; i++) entries.add(constants(mod, GAME, mod + "_" + i, "(IIIIIIII)V"));
			mods.put(mod, entries);
		}
		mods.put("d", List.of(constants("d", GAME, "D_X", "()V")));
		Map<String, String> clashes = EnumChecks.clashes(mods);
		assertEquals(Set.of("b", "c"), clashes.keySet());
		assertEquals("it and the mods before it add more constants to g.Kind than an enum can take", clashes.get("b"));
	}
}
