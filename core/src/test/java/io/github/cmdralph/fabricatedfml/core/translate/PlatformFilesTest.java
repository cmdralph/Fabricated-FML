package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

class PlatformFilesTest {
	@Test
	void aPlatformIsReadWhole() throws JsonException {
		Platform read = Platform.parse("""
				{"id": "testplatform", "name": "Test Platform", "version": "5.0", "minecraft": "99.1", "namespace": "official",
				"metadata": "META-INF/test.mods.toml", "loaders": {"javafml": "3"}, "mixinLevels": {"0.17.1": "0.19.0", "0.17.5": "0.20.0"},
				"defaultMixin": "0.17.1", "modMarkers": ["Lapi/Mod;"], "hookMarkers": ["Lapi/Hook;"], "tweakable": ["game/"],
				"clientPackages": ["game/client/"], "suppliedLibraries": ["lib:supplied"],
				"unsupported": {"META-INF/services/api.Processor": "it changes classes itself"}, "languageService": "api.Language",
				"languageBase": "api/Base", "versionLookup": "api/Jar.version(Ljava/lang/Class;)Ljava/util/Optional;",
				"redirects": {"java/lang/ModuleLayer.findModule(Ljava/lang/String;)Ljava/util/Optional;": "ours/Layers.findModule"},
				"typeChecks": {"api/Loader": "ours/Loaders.is"}}""");
		assertEquals(TestPlatform.PLATFORM, read);
		assertTrue(read.isClientOnly("game/client/Screen"));
		assertFalse(read.isClientOnly("game/Level"));
		assertThrows(JsonException.class, () -> Platform.parse("{\"id\": \"x\"}"));
	}

	@Test
	void aMixinBehaviourGetsTheHighestLevelNotAboveIt() {
		assertEquals("0.19.0", TestPlatform.PLATFORM.loaderFor("0.17.4"));
		assertEquals("0.20.0", TestPlatform.PLATFORM.loaderFor("0.18.0"));
		assertNull(TestPlatform.PLATFORM.loaderFor("0.16.0"));
	}

	@Test
	void seamsAreNeededForWhatModsHitAndAlwaysWithoutTriggers() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"base\", \"configs\": [\"a.json\"]}, {\"id\": \"event\", \"configs\": [\"b.json\"], \"triggers\": [\"api/Event\"]}]}");
		assertEquals(List.of("base"), seams.needed(Set.of()).stream().map(Seams.Seam::id).toList());
		assertEquals(List.of("base", "event"), seams.needed(Set.of("api/Event")).stream().map(Seams.Seam::id).toList());
		assertThrows(JsonException.class, () -> Seams.parse("{}"));
	}

	private static List<String> written(String more, Set<String> loaded) throws MetadataException {
		return FabricMetadata.write(ModsTomlParser.parse(TestPlatform.toml("my.mod", more), null), TestPlatform.PLATFORM, "x.classtweaker", loaded);
	}

	@Test
	void eachMixinLevelIsAModOfItsOwn() throws MetadataException, JsonException {
		List<String> written = written("[[mixins]]\nconfig = \"a.json\"\n[[mixins]]\nconfig = \"b.json\"\nbehaviorVersion = \"0.17.5\"\n"
				+ "[[mixins]]\nconfig = \"c.json\"\nrequiredMods = [\"absent\"]\n", Set.of("my.mod"));
		assertEquals(2, written.size());
		Map<String, Object> main = Json.parseObject(written.get(0));
		assertEquals("my-mod", main.get("id"));
		assertEquals(List.of("a.json"), main.get("mixins"));
		assertEquals("x.classtweaker", main.get("accessWidener"));
		assertEquals(Map.of("fabricloader", ">=0.19.0"), main.get("depends"));
		Map<String, Object> second = Json.parseObject(written.get(1));
		assertEquals(List.of("b.json"), second.get("mixins"));
		assertEquals(Map.of("fabricloader", ">=0.20.0"), second.get("depends"));
	}

	@Test
	void aMixinLevelThePlatformDroppedIsRefused() {
		assertThrows(MetadataException.class, () -> written("[[mixins]]\nconfig = \"a.json\"\nbehaviorVersion = \"0.16.0\"\n", Set.of()));
	}
}
