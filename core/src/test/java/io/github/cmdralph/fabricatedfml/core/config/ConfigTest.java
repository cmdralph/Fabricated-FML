package io.github.cmdralph.fabricatedfml.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigTest {
	@TempDir
	Path dir;

	private Config.Loaded load(String text) throws IOException {
		Path file = dir.resolve(Config.FILE_NAME);
		Files.writeString(file, text);
		Config.Loaded loaded = Config.load(file);
		assertEquals(text, Files.readString(file), "the player's file is never written to");
		return loaded;
	}

	private static void assertDefaults(Config config) {
		assertEquals(List.of(), config.disabledMods());
		assertEquals(List.of(), config.confirmedMissingMods());
		assertEquals(5, config.cacheUnusedLaunches());
		assertFalse(config.allHooks());
	}

	@Test
	void writesACommentedDefaultThatReadsBack() throws IOException {
		Path file = dir.resolve("config").resolve(Config.FILE_NAME);
		Config.Loaded first = Config.load(file);
		assertDefaults(first.config());
		assertEquals(List.of(), first.warnings());
		assertTrue(Files.readString(file).contains("// Ids of NeoForge or Forge mods"));
		Config.Loaded second = Config.load(file);
		assertDefaults(second.config());
		assertEquals(List.of(), second.warnings());
	}

	@Test
	void readsSettingsSorted() throws IOException {
		Config.Loaded loaded = load("""
				// mine
				{ "disabledMods": ["b", "a", "b"], "confirmedMissingMods": ["c"], "cacheUnusedLaunches": 2, "allHooks": true, }
				""");
		assertEquals(List.of("a", "b"), loaded.config().disabledMods());
		assertEquals(List.of("c"), loaded.config().confirmedMissingMods());
		assertEquals(2, loaded.config().cacheUnusedLaunches());
		assertTrue(loaded.config().allHooks());
		assertEquals(List.of(), loaded.warnings());
	}

	@Test
	void unknownSettingsStayInTheFileAndAreNamed() throws IOException {
		Config.Loaded loaded = load("{\"later\": {\"x\": 1}, \"disabledMods\": [\"a\"]}");
		assertEquals(List.of("a"), loaded.config().disabledMods());
		assertEquals(List.of("Unknown setting later ignored"), loaded.warnings());
	}

	@Test
	void wrongValuesFallBackOneByOne() throws IOException {
		for (String launches : List.of("0", "1001", "2.5", "\"3\"", "1e999")) {
			Config.Loaded loaded = load("{\"disabledMods\": \"a\", \"confirmedMissingMods\": [1, \"b\"], \"cacheUnusedLaunches\": "
					+ launches + ", \"allHooks\": 1}");
			assertEquals(List.of(), loaded.config().disabledMods());
			assertEquals(List.of("b"), loaded.config().confirmedMissingMods());
			assertEquals(5, loaded.config().cacheUnusedLaunches(), launches);
			assertFalse(loaded.config().allHooks());
			assertEquals(4, loaded.warnings().size(), launches);
		}
	}

	@Test
	void brokenFilesGiveDefaultsWithAWarning() throws IOException {
		for (String text : List.of("{", "[]", "", "[".repeat(100_000), " ".repeat((1 << 20) + 1) + "{}")) {
			Config.Loaded loaded = load(text);
			assertDefaults(loaded.config());
			assertEquals(1, loaded.warnings().size());
		}
	}

	@Test
	void unreadableAndUncreatableFilesGiveDefaultsWithAWarning() throws IOException {
		Path directory = Files.createDirectory(dir.resolve("folder"));
		Config.Loaded unreadable = Config.load(directory);
		assertDefaults(unreadable.config());
		assertEquals(1, unreadable.warnings().size());
		Path plain = Files.writeString(dir.resolve("plain"), "");
		Config.Loaded uncreatable = Config.load(plain.resolve("sub").resolve(Config.FILE_NAME));
		assertDefaults(uncreatable.config());
		assertEquals(1, uncreatable.warnings().size());
	}

	@Test
	void onlyDisabledModsChangeTheFingerprint() throws IOException {
		String base = load("{}").config().fingerprint();
		assertEquals(base, load("{\"confirmedMissingMods\": [\"a\"], \"cacheUnusedLaunches\": 9}").config().fingerprint());
		String disabled = load("{\"disabledMods\": [\"b\", \"a\"]}").config().fingerprint();
		assertNotEquals(base, disabled);
		assertEquals(disabled, load("{\"disabledMods\": [\"a\", \"b\"]}").config().fingerprint());
		assertNotEquals(load("{\"disabledMods\": [\"a,b\"]}").config().fingerprint(), disabled);
	}
}
