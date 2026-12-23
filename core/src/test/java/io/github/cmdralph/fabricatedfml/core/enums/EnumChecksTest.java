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
		assertEquals(List.of("Found duplicate field ALPHA_A for enum " + COLOUR + ", listed twice by mod alpha"),
				problems(fromMethod(SOURCES, "colour"), fromMethod(SOURCES, "colour")));
		// Two mods of one jar: both are named, each once.
		assertEquals(List.of("Found duplicate field ONETWO_A for enum g/Kind, provided by mods one and onetwo"),
				problems(constants("onetwo", GAME, "ONETWO_A", TEXT_NUMBER, "onetwo:a", 1), constants("one", GAME, "ONETWO_A", TEXT_NUMBER, "one:a", 1)));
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
	void givesANameToTheModWithTheLongestIdThatFitsIt() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		mods.put("abc", List.of(constants("abc", GAME, "ABC_X", "()V")));
		mods.put("fine", List.of(constants("fine", GAME, "FINE_X", "()V"), constants("fine", COLOUR, "ABC_X", "()V")));
		mods.put("ab", List.of(constants("ab", GAME, "ABC_X", "()V")));
		assertEquals(Map.of("ab", "Found duplicate field ABC_X for enum g/Kind, provided by mods ab and abc; abc keeps it, as its id fits the name best"),
				EnumChecks.clashes(mods));
	}

	@Test
	void leavesAModThatLosesOnlyToOneThatLosesItself() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		mods.put("p", List.of(constants("ab", GAME, "ABC_X", "()V")));
		mods.put("q", List.of(constants("abc", GAME, "ABC_X", "()V"), constants("de", GAME, "DEF_X", "()V")));
		mods.put("r", List.of(constants("def", GAME, "DEF_X", "()V")));
		assertEquals(Set.of("q"), EnumChecks.clashes(mods).keySet());
		// Two jars that each lose to the other: the later one goes.
		mods.clear();
		mods.put("p", List.of(constants("ab", GAME, "ABC_X", "()V"), constants("def", GAME, "DEF_X", "()V")));
		mods.put("q", List.of(constants("abc", GAME, "ABC_X", "()V"), constants("de", GAME, "DEF_X", "()V")));
		assertEquals(Set.of("q"), EnumChecks.clashes(mods).keySet());
	}

	private static List<EnumEntry> many(String mod, String target, int count) {
		List<EnumEntry> entries = new ArrayList<>();
		for (int i = 0; i < count; i++) entries.add(constants(mod, target, mod + "_" + i, "(IIIIIIII)V", 100, 100, 100, 100, 100, 100, 100, 100));
		return entries;
	}

	@Test
	void leavesOutTheModThatUsesUpTheRoomAndNotWhicheverComesLater() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		mods.put("small", many("small", GAME, 1));
		mods.put("huge", many("huge", GAME, 1900));
		mods.put("later", many("later", GAME, 100));
		assertEquals(Map.of("huge", "its constants take the most room in g.Kind, to which the mods add more than an enum can take"),
				EnumChecks.clashes(mods));
		// What goes for that takes no name from another mod.
		mods.put("hu", List.of(constants("hu", GAME, "huge_0", "()V")));
		assertEquals(Set.of("huge"), EnumChecks.clashes(mods).keySet());
	}

	@Test
	void keepsModsWhoseConstantsAreFarFromFillingAnEnum() {
		Map<String, List<EnumEntry>> mods = new LinkedHashMap<>();
		for (String mod : List.of("aaa", "bbb", "ccc", "ddd")) mods.put(mod, many(mod, GAME, 250));
		assertEquals(Map.of(), EnumChecks.clashes(mods));
	}
}
