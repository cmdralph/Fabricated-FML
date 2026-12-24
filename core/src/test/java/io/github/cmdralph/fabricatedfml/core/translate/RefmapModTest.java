package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;

/**
 * A Forge mod's mixin names classes, methods and calls as Mojang does, as these are the keys of its refmap, and only what
 * the refmap says they stand for are the game's names. So whatever is read off an annotation goes through the refmap.
 */
class RefmapModTest {
	private static final String GAMES = "Lgame/Table;load(Ljava/lang/String;)Ljava/lang/Object;";
	private static final String PLATFORMS = "Lgame/Table;load(Ljava/lang/String;I)Ljava/lang/Object;";
	private static final String CONFIG = "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"], \"refmap\": \"r.json\","
			+ " \"injectors\": {\"defaultRequire\": 1}}";

	@TempDir
	Path folder;

	@Test
	void aMethodThatASeamAsksAboutIsMarkedByTheNameItsKeyStandsFor() throws IOException, JsonException {
		Set<String> triggers = triggers("""
				@Mixin(targets = "mojang.Layouts")
				abstract class M {
					@Inject(method = "tick", at = @At("HEAD"))
					private void ours(CallbackInfo info) { }
				}
				""", "{\"mappings\": {\"mod/M\": {\"mojang.Layouts\": \"game/Layouts\", \"tick\": \"Lgame/Layouts;method_5773()V\"}}}");
		assertEquals(Set.of("@game/Layouts.method_5773"), triggers);
	}

	/** A key that the refmap doesn't have is the name itself, as Mixin takes it. */
	@Test
	void aSelectorThatTheRefmapLacksIsTakenAsWritten() throws IOException, JsonException {
		Set<String> triggers = triggers("""
				@Mixin(targets = "game.Layouts")
				abstract class M {
					@Inject(method = "method_5773", at = @At("HEAD"))
					private void ours(CallbackInfo info) { }
				}
				""", "{\"mappings\": {\"mod/Other\": {\"method_5773\": \"Lgame/Layouts;other()V\"}}}");
		assertEquals(Set.of("@game/Layouts.method_5773"), triggers);
	}

	/** A refmap that can't be read is Mixin's to complain about; what is written is then all there is to go by. */
	@Test
	void aRefmapThatCantBeReadLeavesWhatIsWritten() throws IOException, JsonException {
		Set<String> triggers = triggers("""
				@Mixin(targets = "game.Layouts")
				abstract class M {
					@Inject(method = "method_5773", at = @At("HEAD"))
					private void ours(CallbackInfo info) { }
				}
				""", "no refmap");
		assertEquals(Set.of("@game/Layouts.method_5773"), triggers);
	}

	@Test
	void aPointIsMovedThoughItAndItsMethodAreKeys() throws IOException {
		Map<String, byte[]> classes = MixinFixture.classes("""
				package game;
				public class Table {
					public static Object load(String name) { return name; }
				}
				""", """
				package game;
				public class Start {
					public static void start() { Table.load("a"); }
				}
				""", MixinFixture.source("""
				@Mixin(targets = "mojang.Start")
				abstract class M {
					@Inject(method = "begin", at = @At(value = "INVOKE", target = "Lmojang/Table;read(Ljava/lang/String;I)"))
					private static void ours(CallbackInfo info) { }
				}
				"""));
		TranslationFixture fixture = game(classes);
		fixture.calls = new ChangedCalls(Map.of("game/Start#start()V", Map.of(PLATFORMS, GAMES)));
		Translator.Translated one = launch(fixture, classes, "{\"mappings\": {\"mod/M\": {\"mojang.Start\": \"game/Start\", \"begin\": \"start\","
				+ " \"Lmojang/Table;read(Ljava/lang/String;I)\": \"" + PLATFORMS + "\"}}}");
		assertEquals(List.of(), one.verdict().broken());
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			String mixin = new String(overlay.getInputStream(overlay.getEntry("mod/M.class")).readAllBytes(), StandardCharsets.ISO_8859_1);
			assertTrue(mixin.contains(GAMES));
			assertFalse(mixin.contains("Lmojang/Table;read"));
		}
	}

	private static TranslationFixture game(Map<String, byte[]> classes) {
		TranslationFixture fixture = new TranslationFixture();
		classes.forEach((name, data) -> {
			if (name.startsWith("game/")) fixture.game.put(name, data);
		});
		return fixture;
	}

	private Translator.Translated launch(TranslationFixture fixture, Map<String, byte[]> classes, String refmap) throws IOException {
		Path jar = TranslationFixture.mod("starter", "[[mixins]]\nconfig = \"starter.mixins.json\"", classes.get("mod/M"))
				.text("starter.mixins.json", CONFIG).text("r.json", refmap).write(folder.resolve("starter.jar"));
		return fixture.launch(folder.resolve("game"), TestPlatform.parts(false), List.of(jar)).get("starter");
	}

	/** What a mod with this mixin hits, where seams ask for the game's {@code method_5773} or the class at large. */
	private Set<String> triggers(String mixin, String refmap) throws IOException, JsonException {
		Map<String, byte[]> classes = MixinFixture.classes("""
				package game;
				public class Layouts {
					public void method_5773() { }
				}
				""", MixinFixture.source(mixin));
		TranslationFixture fixture = game(classes);
		fixture.marked = Seams.parse("{\"seams\": [{\"id\": \"s\", \"triggers\": [\"@game/Layouts\", \"@game/Layouts.method_5773\"]}]}");
		return launch(fixture, classes, refmap).verdict().triggers();
	}
}
