package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/** A hook that takes the last call of a method: what a mod's mixin does there would never run. */
class HookClashesUncalledTest {
	private static final String WORLD = "game/World";

	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class World {
				public void boot() { World.wrap(); }
				public static void wrap() { }
			}
			""");

	private static final String TABLE = """
			{"client": {"game/World#wrap()V": ["game/World#boot()V", "game/Night#fall()V"]},
			 "server": {"game/World#wrap()V": ["game/World#boot()V"]}}
			""";

	private static final Set<String> CLIENT = Set.of("boot()V");

	private static GamePatches patches(String table) {
		byte[] file = table.getBytes(StandardCharsets.UTF_8);
		return new GamePatches(List.of(GamePatches.UNCALLED), name -> name.equals(GamePatches.UNCALLED) ? file : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	private static List<HookClashes.Clash> find(Installed mod, boolean client) throws IOException {
		return HookClashes.find(List.of(mod), GAME::get, patches(TABLE), client);
	}

	private static Map<String, Set<String>> kept(String... bodies) throws IOException {
		return HookClashes.kept(find(HookClashesTest.mod("m", bodies), true));
	}

	private static String inject(String method) {
		return "@Inject(method = \"" + method + "\", at = @At(\"HEAD\")) private static void at(CallbackInfo info) { }";
	}

	@Test
	void theHooksThatTookTheCallsStayTheGames() throws IOException {
		List<HookClashes.Clash> found = find(HookClashesTest.mod("m", inject("wrap")), true);
		assertEquals(List.of(
				new HookClashes.Clash("game/Night", "fall()V", "m", "mod/M0", "nothing would call game.World#wrap any more, which the mixin changes"),
				new HookClashes.Clash(WORLD, "boot()V", "m", "mod/M0", "nothing would call game.World#wrap any more, which the mixin changes")), found);
		assertEquals(Map.of(WORLD, CLIENT), HookClashes.kept(find(HookClashesTest.mod("m", inject("wrap")), false)));
	}

	@Test
	void anOverwriteOfOneWouldNeverRunEither() throws IOException {
		assertEquals(Set.of("boot()V"), kept("@Overwrite public static void wrap() { }").get(WORLD));
	}

	@Test
	void aMixinThatDoesNothingToTheMethodKeepsNoHookAway() throws IOException {
		assertEquals(Map.of(), kept("@Inject(method = \"boot\", at = @At(\"HEAD\")) private void at(CallbackInfo info) { }"));
		assertEquals(Map.of(), kept("@Shadow public static void wrap() { }", "@Unique private void other() { }"));
	}

	/** The mod itself calls it then, so what it puts there runs. */
	@Test
	void aModThatCallsTheMethodItselfNeedsNoCallOfTheGames() throws IOException {
		assertEquals(Map.of(), kept(inject("wrap"),
				"@Shadow public static void wrap() { }\n@Inject(method = \"boot\", at = @At(\"HEAD\")) private void call(CallbackInfo info) { wrap(); }"));
	}

	@Test
	void aShadowByAnotherNameAndAMethodReferenceAreCallsToo() throws IOException {
		assertEquals(Map.of(), kept(inject("wrap"), "@Shadow(prefix = \"own$\") public static void own$wrap() { }\n"
				+ "@Unique private void call() { own$wrap(); }"));
		assertEquals(Map.of(), kept(inject("wrap"), "@Shadow public static void wrap() { }\n"
				+ "@Unique private Runnable call() { return M1::wrap; }"));
	}

	@Test
	void anInvokerIsACallToo() throws IOException {
		assertEquals(Map.of(), kept(inject("wrap"), "@org.spongepowered.asm.mixin.gen.Invoker(\"wrap\") static void callWrap() { }"));
		assertEquals(Map.of(), kept(inject("wrap"), "@org.spongepowered.asm.mixin.gen.Invoker static void invokeWrap() { }"));
	}

	/** One the mod's mixins only declare says nothing: they may never call it. */
	@Test
	void anInvokerOfAnotherMethodIsNoCallOfThisOne() throws IOException {
		assertEquals(Set.of("boot()V"), kept(inject("wrap"), "@org.spongepowered.asm.mixin.gen.Invoker(\"boot\") abstract void callBoot();").get(WORLD));
	}

	@Test
	void aCallInAnotherClassOfTheModIsACallToo() throws IOException {
		Installed mod = HookClashesTest.mod("m", inject("wrap"));
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\nabstract class M0 { " + inject("wrap") + " }"),
				MixinFixture.source("@Mixin(Other.class)\nabstract class Elsewhere { @Unique private void call() { World.wrap(); } }"),
				"package game; public class World { public static void wrap() { } }", "package game; public class Other { }")
				.forEach((type, data) -> files.put(type + ".class", data));
		files.put("m.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M0\", \"Elsewhere\"]}".getBytes(StandardCharsets.UTF_8));
		Installed calling = new Installed("m", mod.mixinConfigs(), null, files::get);
		assertEquals(List.of(), find(calling, true));
	}

	/** Where there is too much to tell what the mod calls itself, it is taken to call nothing. */
	@Test
	void mixinsThatTakeTooMuchToLookThroughKeepTheHooksThatTookTheCalls() throws IOException {
		Installed mod = HookClashesTest.mod("m", inject("wrap"), "@Shadow public static void wrap() { }\n@Unique private void call() { wrap(); }");
		for (long work : new long[] {0, 10, 30, 100, 300, 1000, 3000}) {
			Map<String, Set<String>> kept = HookClashes.kept(HookClashes.find(List.of(mod), GAME::get, ClassBytesSource.EMPTY, patches(TABLE), true, work));
			assertTrue(!kept.containsKey(WORLD) || kept.get(WORLD).equals(CLIENT), work + ": " + kept);
			if (work <= 10) assertEquals(CLIENT, kept.get(WORLD), "work " + work);
		}
	}

	/** What only the dead method runs can't be what runs it. */
	@Test
	void aCallMadeInsideTheDeadMethodIsNone() throws IOException {
		String shadow = "@Shadow public static void wrap() { }\n";
		String again = "@Inject(method = \"wrap\", at = @At(\"HEAD\")) private static void at(CallbackInfo info) { wrap(); }";
		assertEquals(CLIENT, kept(shadow + again).get(WORLD));
		assertEquals(CLIENT, kept("@Overwrite public static void wrap() { wrap(); }").get(WORLD));
		assertEquals(CLIENT, kept(inject("wrap"), "@Overwrite public static void wrap() { wrap(); }").get(WORLD));
		String helped = "@Unique private static void again() { wrap(); }\n"
				+ "@Inject(method = \"wrap\", at = @At(\"HEAD\")) private static void at(CallbackInfo info) { again(); }";
		assertEquals(CLIENT, kept(shadow + helped).get(WORLD));
		String later = "@Inject(method = \"wrap\", at = @At(\"HEAD\")) private static void at(CallbackInfo info) { Runnable run = () -> wrap(); }";
		assertEquals(CLIENT, kept(shadow + later).get(WORLD));
	}

	@Test
	void deadMethodsThatOnlyCallEachOtherStayDead() throws IOException {
		Map<String, byte[]> game = MixinFixture.classes("""
				package game;
				public class World {
					public void boot() { World.wrap(); World.wind(); }
					public static void wrap() { }
					public static void wind() { }
				}
				""");
		byte[] table = """
				{"client": {"game/World#wrap()V": ["game/World#boot()V"], "game/World#wind()V": ["game/World#boot()V"]}}
				""".getBytes(StandardCharsets.UTF_8);
		GamePatches patches = new GamePatches(List.of(GamePatches.UNCALLED), name -> table,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		Installed mod = HookClashesTest.mod("m", "@Shadow public static void wrap() { }\n@Shadow public static void wind() { }\n"
				+ "@Inject(method = \"wrap\", at = @At(\"HEAD\")) private static void one(CallbackInfo info) { wind(); }\n"
				+ "@Inject(method = \"wind\", at = @At(\"HEAD\")) private static void two(CallbackInfo info) { wrap(); }");
		assertEquals(Map.of(WORLD, CLIENT), HookClashes.kept(HookClashes.find(List.of(mod), game::get, patches, true)));
		// One call from elsewhere and both run.
		Installed called = HookClashesTest.mod("m", "@Shadow public static void wrap() { }\n@Shadow public static void wind() { }\n"
				+ "@Inject(method = \"wrap\", at = @At(\"HEAD\")) private static void one(CallbackInfo info) { wind(); }\n"
				+ "@Inject(method = \"wind\", at = @At(\"HEAD\")) private static void two(CallbackInfo info) { wrap(); }\n"
				+ "@Inject(method = \"boot\", at = @At(\"HEAD\")) private void three(CallbackInfo info) { wrap(); }");
		assertEquals(Map.of(), HookClashes.kept(HookClashes.find(List.of(called), game::get, patches, true)));
	}

	@Test
	void aTableThatCantBeReadStopsTheLaunch() {
		assertThrows(IOException.class, () -> HookClashes.find(List.of(HookClashesTest.mod("m", inject("wrap"))), GAME::get, patches("{]"), true));
		assertThrows(IOException.class,
				() -> HookClashes.find(List.of(HookClashesTest.mod("m", inject("wrap"))), GAME::get, patches("{\"client\": 3}"), true));
	}
}
