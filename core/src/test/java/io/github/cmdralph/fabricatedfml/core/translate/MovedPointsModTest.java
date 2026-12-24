package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;

/** A mod whose mixin goes by a call that the platform changes in a method that stays the game's. */
class MovedPointsModTest {
	private static final String GAMES = "Lgame/Table;load(Ljava/lang/String;)Ljava/lang/Object;";
	private static final String PLATFORMS = "Lgame/Table;load(Ljava/lang/String;I)Ljava/lang/Object;";

	@TempDir
	Path folder;

	@Test
	void theMixinGoesByTheGamesCallInACopy() throws IOException {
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
				""", "package api; public class Loader { }", MixinFixture.source("""
				@Mixin(Start.class)
				abstract class M {
					@Inject(method = "start", at = @At(value = "INVOKE", target = "%s"))
					private static void ours(CallbackInfo info) { if ((Object) info instanceof api.Loader) return; }
				}
				""".formatted(PLATFORMS)));
		TranslationFixture fixture = new TranslationFixture();
		fixture.game.put("game/Table", classes.get("game/Table"));
		fixture.game.put("game/Start", classes.get("game/Start"));
		Path jar = TranslationFixture.mod("starter", "[[mixins]]\nconfig = \"starter.mixins.json\"", classes.get("mod/M"))
				.text("starter.mixins.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"], \"injectors\": {\"defaultRequire\": 1}}")
				.write(folder.resolve("starter.jar"));

		Translator.Translated without = fixture.launch(folder.resolve("without"), TestPlatform.parts(false), List.of(jar)).get("starter");
		assertTrue(without.verdict().broken().toString().contains("finds 0"), without.verdict().broken().toString());

		fixture.calls = new ChangedCalls(Map.of("game/Start#start()V", Map.of(PLATFORMS, GAMES)));
		Translator.Translated one = fixture.launch(folder.resolve("game"), TestPlatform.parts(false), List.of(jar)).get("starter");
		assertEquals(List.of(), one.verdict().broken());
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			String mixin = new String(overlay.getInputStream(overlay.getEntry("mod/M.class")).readAllBytes(), StandardCharsets.ISO_8859_1);
			assertTrue(mixin.contains(GAMES));
			assertFalse(mixin.contains(PLATFORMS));
			// What a copy is made for besides is in the same one.
			assertTrue(mixin.contains("ours/Loaders"));
		}
	}
}
