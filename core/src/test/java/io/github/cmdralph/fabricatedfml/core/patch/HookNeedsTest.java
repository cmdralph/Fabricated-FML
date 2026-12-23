package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;

class HookNeedsTest {
	private static HookClashes.Clash clash(String at, String mod) {
		int split = at.indexOf('#');
		return new HookClashes.Clash(at.substring(0, split), at.substring(split + 1), mod, "mod/" + mod, "it replaces it");
	}

	private static GamePatches patches(String needs) {
		byte[] file = needs.getBytes(StandardCharsets.UTF_8);
		return new GamePatches(List.of(GamePatches.NEEDS), name -> name.equals(GamePatches.NEEDS) ? file : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	/** By hook, the groups it relies on, each of hooks separated by spaces. */
	private static String needs(Map<String, List<String>> groups) {
		Map<String, Object> needs = new LinkedHashMap<>();
		groups.forEach((hook, some) -> needs.put(hook, some.stream().map(group -> List.of(group.split(" "))).toList()));
		return Json.write(needs, false);
	}

	/** By method that stays the game's, the mod and the reason. */
	private static Map<String, String> extended(Map<String, List<String>> groups, HookClashes.Clash... clashes) throws IOException {
		Map<String, String> extended = new LinkedHashMap<>();
		for (HookClashes.Clash clash : HookNeeds.extend(List.of(clashes), patches(needs(groups)))) {
			assertTrue(extended.put(clash.type() + "#" + clash.method(), clash.mod() + ": " + clash.reason()) == null, clash.toString());
		}
		return extended;
	}

	@Test
	void whatTakesOffTheStackStaysTheGamesWithWhatPutsOnIt() throws IOException {
		List<HookClashes.Clash> found = HookNeeds.extend(List.of(clash("g/World#push()V", "sodium")),
				patches(needs(Map.of("g/World#pop()V", List.of("g/World#push()V"), "g/World#push()V", List.of("g/World#pop()V")))));
		assertEquals(List.of(new HookClashes.Clash("g/World", "pop()V", "sodium", "mod/sodium", "it relies on g.World#push, which stays the game's"),
				clash("g/World#push()V", "sodium")), found);
	}

	@Test
	void oneWriterThatStaysIsEnough() throws IOException {
		Map<String, List<String>> groups = Map.of("g/World#read()V", List.of("g/World#one()V g/World#two()V"));
		assertEquals(Set.of("g/World#one()V"), extended(groups, clash("g/World#one()V", "a")).keySet());
		assertEquals(Set.of("g/World#one()V", "g/World#two()V", "g/World#read()V"),
				extended(groups, clash("g/World#one()V", "a"), clash("g/World#two()V", "b")).keySet());
	}

	@Test
	void eachOfTwoRequiredFillersIsNeeded() throws IOException {
		Map<String, List<String>> groups = Map.of("g/World#read()V", List.of("g/World#<init>()V", "g/World#<init>(I)V"));
		assertEquals("a: it relies on g.World#<init>, which stays the game's",
				extended(groups, clash("g/World#<init>(I)V", "a")).get("g/World#read()V"));
		assertEquals(Set.of("g/World#<init>()V", "g/World#read()V"), extended(groups, clash("g/World#<init>()V", "a")).keySet());
	}

	@Test
	void aChainGoesAllTheWayEachNamingWhatItReliesOn() throws IOException {
		Map<String, List<String>> groups = Map.of("g/C#c()V", List.of("g/B#b()V"), "g/B#b()V", List.of("g/A#a()V"), "g/D#d()V",
				List.of("g/C#c()V"), "g/E#e()V", List.of("g/Z#z()V"));
		Map<String, String> found = extended(groups, clash("g/A#a()V", "mod"));
		assertEquals(Set.of("g/A#a()V", "g/B#b()V", "g/C#c()V", "g/D#d()V"), found.keySet());
		assertEquals("mod: it relies on g.A#a, which stays the game's", found.get("g/B#b()V"));
		assertEquals("mod: it relies on g.B#b, which stays the game's", found.get("g/C#c()V"));
		assertEquals("mod: it relies on g.C#c, which stays the game's", found.get("g/D#d()V"));
	}

	@Test
	void aHookThatIsGoneForItsOwnSakeIsSaidSoOnceAndACircleEnds() throws IOException {
		Map<String, List<String>> groups = Map.of("g/World#a()V", List.of("g/World#b()V"), "g/World#b()V", List.of("g/World#a()V"));
		Map<String, String> found = assertTimeoutPreemptively(Duration.ofSeconds(30),
				() -> extended(groups, clash("g/World#a()V", "x"), clash("g/World#b()V", "y")));
		assertEquals(Map.of("g/World#a()V", "x: it replaces it", "g/World#b()V", "y: it replaces it"), found);
		assertEquals(2, HookNeeds.extend(List.of(clash("g/World#a()V", "x"), clash("g/World#a()V", "y")), patches(needs(Map.of()))).size());
	}

	@Test
	void theResultIsInTheOrderOfTheClashesEveryTime() throws IOException {
		Map<String, List<String>> groups = new LinkedHashMap<>();
		groups.put("g/World#z()V", List.of("g/World#a()V g/World#b()V"));
		groups.put("g/World#c()V", List.of("g/World#a()V"));
		GamePatches patches = patches(needs(groups));
		List<HookClashes.Clash> first = HookNeeds.extend(List.of(clash("g/World#a()V", "a"), clash("g/World#b()V", "b")), patches);
		assertEquals(first, HookNeeds.extend(List.of(clash("g/World#a()V", "a"), clash("g/World#b()V", "b")), patches));
		assertEquals(List.of("a()V", "b()V", "c()V", "z()V"), first.stream().map(HookClashes.Clash::method).toList());
	}

	@Test
	void theFileIsNotReadWhereNothingStaysTheGames() throws IOException {
		GamePatches patches = new GamePatches(List.of(GamePatches.NEEDS), name -> {
			throw new AssertionError("read " + name);
		}, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		assertEquals(List.of(), HookNeeds.extend(List.of(), patches));
	}

	@Test
	void aLibraryWithoutTheFileAddsNothing() throws IOException {
		GamePatches none = new GamePatches(List.of(), name -> {
			throw new AssertionError("read " + name);
		}, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		List<HookClashes.Clash> clashes = List.of(clash("g/World#a()V", "a"));
		assertEquals(clashes, HookNeeds.extend(clashes, none));
	}

	/** A library with a hook for each of the two methods of game.Level, and this file of what hooks rely on. */
	private static GamePatches hooked(Map<String, List<String>> groups) {
		byte[] game = MixinFixture.classes(
				"package game; public class Level { public static int first() { return 1; } public static int second() { return 2; } }")
				.get("game/Level");
		byte[] platform = MixinFixture.classes(
				"package game; public class Level { public static int first() { return 10; } public static int second() { return 20; } }")
				.get("game/Level");
		Map<String, byte[]> files = Map.of(ClassRecipes.HOOKS + "game/Level" + ClassRecipes.SUFFIX,
				TestRecipes.file(game, platform, List.of("first()I", "second()I")), GamePatches.NEEDS,
				needs(groups).getBytes(StandardCharsets.UTF_8));
		return new GamePatches(files.keySet(), files::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	@Test
	void whatAMixedClassBringsComesWithAllItReliesOnButNothingThatStaysTheGames() throws IOException {
		Map<String, List<String>> groups = new LinkedHashMap<>();
		groups.put("game/Level#first()I", List.of("game/Stack#push()V game/Stack#other()V"));
		groups.put("game/Stack#push()V", List.of("game/Stack#<init>()V", "game/Level#first()I"));
		groups.put("game/Stack#other()V", List.of("game/Far#far()V"));
		groups.put("game/Level#second()I", List.of("game/Gone#only()V"));

		Map<String, Set<String>> wanted = PatchedGame.wanted(hooked(groups), Map.of(), Set.of("game/Level"),
				Map.of("game/Level", Set.of("second()I"), "game/Stack", Set.of("other()V")));

		assertEquals(Map.of("game/Level", Set.of("first()I"), "game/Stack", Set.of("<init>()V", "push()V")), wanted);
	}

	@Test
	void whatTheSeamsBringIsKeptBesideWhatAMixedClassReliesOn() throws IOException {
		Map<String, Set<String>> wanted = PatchedGame.wanted(hooked(Map.of("game/Level#first()I", List.of("game/Stack#push()V"))),
				Map.of("game/Stack", Set.of("pop()V")), Set.of("game/Level"), Map.of());
		assertEquals(Map.of("game/Level", Set.of("first()I", "second()I"), "game/Stack", Set.of("pop()V", "push()V")), wanted);
	}

	@Test
	void theFileIsNotReadWhereNoMixinBringsAHook() throws IOException {
		GamePatches patches = new GamePatches(List.of(GamePatches.NEEDS), name -> {
			throw new AssertionError("read " + name);
		}, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		Map<String, Set<String>> seams = Map.of("game/Level", Set.of("first()I"));
		assertEquals(seams, PatchedGame.wanted(patches, seams, Set.of(), Map.of()));
		assertEquals(seams, PatchedGame.wanted(patches, seams, Set.of("game/Other"), Map.of()));
	}

	@Test
	void aBrokenFileIsSaidToBeBroken() {
		List<String> broken = new ArrayList<>(List.of("{", "[]", "{\"g/World#a()V\": 1}", "{\"g/World#a()V\": [1]}",
				"{\"g/World#a()V\": [[]]}", "{\"g/World#a()V\": [[1]]}", "{\"g/World#a()V\": [[\"b\"]]}", "{\"a\": [[\"g/World#b()V\"]]}",
				"{\"g/World#a()V\": [[\"#b()V\"]]}", "{\"g/World#a()V\": [[\"g/World#\"]]}"));
		for (String needs : broken) {
			IOException thrown = assertThrows(IOException.class,
					() -> HookNeeds.extend(List.of(clash("g/World#b()V", "a")), patches(needs)), needs);
			assertTrue(thrown.getMessage().startsWith("Can't read " + GamePatches.NEEDS + ": "), thrown.getMessage());
		}
	}
}
