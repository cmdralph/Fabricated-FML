package io.github.cmdralph.fabricatedfml.core.enums;

import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.API;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.COLOUR;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.SOURCES;
import static io.github.cmdralph.fabricatedfml.core.enums.EnumExtenderTest.constants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class EnumClashesTest {
	/** An enum of the game, as the table knows it. */
	private static final String GAME = "g/Kind";
	private static final EnumInfo INFO = new EnumInfo(Set.of(), Set.of(), Set.of(), -1, 0, null, EnumPatch.NONE);

	private final EnumTable table = new EnumTable(API, Map.of(GAME, INFO));
	/** What each jar needs. */
	private final Map<String, List<String>> needs = new LinkedHashMap<>();

	private static Map<String, EnumClashes.Lost> find(EnumTable table, Map<String, List<EnumEntry>> jars, Map<String, List<String>> needs) {
		// A mod brings the enum COLOUR, and nobody has any other that isn't the game's.
		return new EnumClashes(table).find(jars, COLOUR::equals, jar -> needs.getOrDefault(jar, List.of()));
	}

	private Set<String> lost(Map<String, List<EnumEntry>> jars) {
		return find(table, jars, needs).keySet();
	}

	private Map<String, String> reasons(Map<String, List<EnumEntry>> jars) {
		Map<String, String> reasons = new LinkedHashMap<>();
		find(table, jars, needs).forEach((jar, lost) -> reasons.put(jar, lost.reason()));
		return reasons;
	}

	@Test
	void givesANameToTheModWithTheLongestIdThatFitsIt() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("abc", List.of(constants("abc", GAME, "ABC_X", "()V")));
		jars.put("fine", List.of(constants("fine", GAME, "FINE_X", "()V"), constants("fine", COLOUR, "ABC_X", "()V")));
		jars.put("ab", List.of(constants("ab", GAME, "ABC_X", "()V")));
		assertEquals(Map.of("ab", "Found duplicate field ABC_X for enum g/Kind, provided by mods ab and abc; abc keeps it, as its id fits the name best"),
				reasons(jars));
		assertEquals("ab", find(table, jars, needs).get("ab").mod());
	}

	@Test
	void leavesAModThatLosesOnlyToOneThatLosesItself() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("p", List.of(constants("ab", GAME, "ABC_X", "()V")));
		jars.put("q", List.of(constants("abc", GAME, "ABC_X", "()V"), constants("de", GAME, "DEF_X", "()V")));
		jars.put("r", List.of(constants("def", GAME, "DEF_X", "()V")));
		assertEquals(Set.of("q"), lost(jars));
		// Two jars that each lose to the other: the later one goes.
		jars.clear();
		jars.put("p", List.of(constants("ab", GAME, "ABC_X", "()V"), constants("def", GAME, "DEF_X", "()V")));
		jars.put("q", List.of(constants("abc", GAME, "ABC_X", "()V"), constants("de", GAME, "DEF_X", "()V")));
		assertEquals(Set.of("q"), lost(jars));
		// Three in a circle, and one that only loses to one of them.
		jars.clear();
		jars.put("p", List.of(constants("x", GAME, "PQ", "()V"), constants("long", GAME, "RP", "()V")));
		jars.put("q", List.of(constants("long", GAME, "PQ", "()V"), constants("x", GAME, "QR", "()V")));
		jars.put("r", List.of(constants("long", GAME, "QR", "()V"), constants("x", GAME, "RP", "()V")));
		jars.put("s", List.of(constants("s", GAME, "PQ", "()V")));
		assertEquals(Set.of("r", "p", "s"), lost(jars));
	}

	@Test
	void leavesTheNameToAJarThatTheOtherCannotBeThereWithout() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("addon", List.of(constants("base_addon", GAME, "BASE_ADDON_X", "()V")));
		jars.put("base", List.of(constants("base", GAME, "BASE_ADDON_X", "()V")));
		// Through another jar, which adds nothing.
		needs.put("addon", List.of("middle"));
		needs.put("middle", List.of("base"));
		jars.put("middle", List.of());
		assertEquals(Map.of("addon", "Found duplicate field BASE_ADDON_X for enum g/Kind, provided by mods base and base_addon; "
				+ "base keeps it, as base_addon can't be there without it"), reasons(jars));
		// Two that need each other go together anyway, so the ids decide.
		needs.put("base", List.of("addon"));
		assertEquals(Set.of("base"), lost(jars));
	}

	@Test
	void leavesOutAJarWhoseModsAddOneName() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("pair", List.of(constants("onetwo", GAME, "ONETWO_A", "()V"), constants("one", GAME, "ONETWO_A", "()V")));
		jars.put("other", List.of(constants("onetwo_other", GAME, "ONETWO_B", "()V")));
		assertEquals(Map.of("pair", "Found duplicate field ONETWO_A for enum g/Kind, provided by mods one and onetwo"), reasons(jars));
	}

	@Test
	void countsNothingForAnEnumThatNobodyHas() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("huge", many("huge", "other/Missing", 2000));
		jars.put("abc", List.of(constants("abc", "other/Missing", "ABC_X", "()V")));
		jars.put("ab", List.of(constants("ab", "other/Missing", "ABC_X", "()V")));
		assertEquals(Set.of(), lost(jars));
		// The enum of a mod that is there counts.
		jars.put("abc", List.of(constants("abc", COLOUR, "ABC_X", "()V")));
		jars.put("ab", List.of(constants("ab", COLOUR, "ABC_X", "()V")));
		jars.put("huge", many("huge", COLOUR, 2000));
		assertEquals(Set.of("huge", "ab"), lost(jars));
	}

	private static List<EnumEntry> many(String mod, String target, int count) {
		List<EnumEntry> entries = new ArrayList<>();
		for (int i = 0; i < count; i++) entries.add(constants(mod, target, mod + "_" + i, "(IIIIIIII)V", 100, 100, 100, 100, 100, 100, 100, 100));
		return entries;
	}

	@Test
	void leavesOutTheModThatUsesUpTheRoomAndNotWhicheverComesLater() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		jars.put("small", many("small", GAME, 1));
		jars.put("huge", many("huge", GAME, 1900));
		jars.put("later", many("later", GAME, 100));
		assertEquals(Map.of("huge", "its constants take the most room in g.Kind, to which the mods add more than an enum can take"),
				reasons(jars));
		// What goes for that takes no name from another mod.
		jars.put("hu", List.of(constants("hu", GAME, "huge_0", "()V")));
		assertEquals(Set.of("huge"), lost(jars));
	}

	@Test
	void keepsModsWhoseConstantsAreFarFromFillingAnEnum() {
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		for (String mod : List.of("aaa", "bbb", "ccc", "ddd")) jars.put(mod, many(mod, GAME, 250));
		assertEquals(Set.of(), lost(jars));
	}

	@Test
	void measuresWithThePatchThatTheEnumGets() {
		EnumInfo paths = new EnumInfo(Set.of(), Set.of(), Set.of(), -1, 0, null, new EnumPatch(List.of(), Map.of(), Map.of(), true, null));
		EnumEntry.FromField source = new EnumEntry.FromField(SOURCES, "COLOUR");
		// As many as just fit an enum as it is, which overfill one whose names are kept as paths. All have names of one length.
		List<EnumEntry> entries = new ArrayList<>();
		int fit = EnumClashes.MAX_CODE / EnumExtender.size(new EnumEntry("alpha", GAME, "ALPHA_10000", "(Ljava/lang/String;I)V", source), INFO);
		for (int i = 0; i < fit; i++) entries.add(new EnumEntry("alpha", GAME, "ALPHA_" + (10_000 + i), "(Ljava/lang/String;I)V", source));
		Map<String, List<EnumEntry>> jars = Map.of("alpha", entries);
		assertEquals(Set.of(), lost(jars));
		assertEquals(Set.of("alpha"), find(new EnumTable(API, Map.of(GAME, paths)), jars, needs).keySet());
	}

	@Test
	void costsNoMoreThanTheEntries() {
		int count = 20_000;
		Map<String, EnumInfo> enums = new LinkedHashMap<>();
		for (int i = 0; i <= count; i++) enums.put("g/E" + i, INFO);
		// Each jar loses to the one before, or would if that one stayed; and many add to an enum that nobody has.
		Map<String, List<EnumEntry>> jars = new LinkedHashMap<>();
		for (int i = 0; i < count; i++) {
			jars.put("jar" + i, List.of(constants("same", "g/E" + i, "SAME_X", "()V"), constants("same", "g/E" + (i + 1), "SAME_X", "()V")));
		}
		for (int i = 0; i < 400; i++) jars.put("more" + i, many("more" + i, "other/Missing", 135));
		// And each needs the one before.
		for (int i = 1; i < 200; i++) needs.put("jar" + i, List.of("jar" + (i - 1)));
		EnumTable large = new EnumTable(API, enums);
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertEquals(count / 2, find(large, jars, needs).size()));
	}
}
