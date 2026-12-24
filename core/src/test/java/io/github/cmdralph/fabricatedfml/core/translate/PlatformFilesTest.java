package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class PlatformFilesTest {
	@TempDir
	Path folder;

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

	/** A platform file of before the dialects stays one, and Forge's names its own. */
	private static Platform forge(String more) throws JsonException {
		return Platform.parse("""
				{"id": "forge", "name": "Forge", "version": "47.4.32", "minecraft": "1.20.1", "namespace": "intermediary",
				"metadata": "META-INF/mods.toml", "loaders": {"javafml": "47", "lowcodefml": "47"}, "mixinLevels": {"0.8.5": "0.11.0"},
				"defaultMixin": "0.8.5", "modMarkers": [], "hookMarkers": [], "tweakable": [], "clientPackages": [],
				"suppliedLibraries": [], "unsupported": {}, "languageService": "api.Language", "languageBase": "api/Base",
				"versionLookup": "api/Jar.version()V", "redirects": {}, "typeChecks": {}""" + more + "}");
	}

	@Test
	void aPlatformFileWithoutADialectIsNeoForges() throws JsonException {
		assertEquals(Dialect.NEOFORGE, forge("").dialect());
		assertEquals(Map.of(), forge("").versionOverrides());
		assertEquals(Dialect.FORGE, forge(", \"dialect\": \"forge\"").dialect());
		assertThrows(JsonException.class, () -> forge(", \"dialect\": \"FORGE\""));
		assertThrows(JsonException.class, () -> forge(", \"dialect\": \"quilt\""));
		assertThrows(JsonException.class, () -> forge(", \"versionOverrides\": []"));
		assertThrows(JsonException.class, () -> forge(", \"versionOverrides\": {\"mod.forge\": \"47.1.79\"}"));
	}

	@Test
	void aRangeIsAlsoTriedWithTheVersionsThePlatformCountsAsItsOwn() throws JsonException, MetadataException {
		Platform platform = forge(", \"versionOverrides\": {\"mod.forge\": [\"47.1.79\"]}");
		assertTrue(platform.inRange("mod", "forge", "[47,)", "47.4.32"));
		assertTrue(platform.inRange("mod", "forge", "[47.1.79,47.2)", "47.4.32"));
		assertFalse(platform.inRange("mod", "forge", "[47.2,47.3)", "47.4.32"));
		assertFalse(platform.inRange("mod", "minecraft", "[47.1.79,47.2)", "1.20.1"));
		assertFalse(platform.inRange("languageloader", "forge", "[47.1.79,47.2)", "47.4.32"));
		assertThrows(MetadataException.class, () -> platform.inRange("mod", "forge", "[2,1]", "47.4.32"));
	}

	@Test
	void metadataIsReadInThePlatformsDialectWithItsVersions() throws JsonException, MetadataException, IOException {
		Platform platform = forge(", \"dialect\": \"forge\"");
		ModFile file = platform.parseMetadata("""
				modLoader="javafml"
				loaderVersion="[47,)"
				license="MIT"
				[[mods]]
				modId="small"
				version="${global.mcVersion}-${global.forgeVersion}"
				[features.small]
				javaVersion="[17,)"
				""", null, name -> false);
		assertEquals("1.20.1-47.4.32", file.first().version());
		assertNull(file.refusal());
		Manifest manifest = new Manifest(new ByteArrayInputStream("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8)));
		assertEquals("47", platform.languageVersion(manifest, "a.Language"));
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

	private Attributes mainSection(Platform platform, String manifest) throws IOException {
		TestJars jar = TestJars.create().text("other", "");
		if (manifest != null) jar.text(JarFile.MANIFEST_NAME, manifest);
		try (SafeArchive archive = SafeArchive.open(jar.write(folder.resolve("mod.jar")), ArchiveLimits.DEFAULTS)) {
			return platform.mainSection(archive);
		}
	}

	/** Forge refuses a jar with such a manifest; taken for none, it would lose its mixins without a word. */
	@Test
	void aManifestThatForgeCannotReadIsNotTakenForNone() throws Exception {
		Platform forge = forge(", \"dialect\": \"forge\"");
		for (String broken : List.of("X-Note:y\n\n", "X-Note: " + "y".repeat(600) + "\n\n", ("X-Note: " + "y".repeat(400) + "\n").repeat(200) + "\n")) {
			assertNull(mainSection(forge(""), broken));
			assertEquals("its MANIFEST.MF can't be read, or its first section is larger than 64 KiB",
					assertThrows(ArchiveException.class, () -> mainSection(forge, broken)).getMessage());
		}
		assertNull(mainSection(forge, null));
		assertEquals("a.mixins.json", mainSection(forge, "MixinConfigs: a.mixins.json\n\n").getValue("MixinConfigs"));
	}

	/** As the build ships it for Forge 1.20.1, with the placeholders it fills in. */
	@Test
	void forgesPlatformFileIsReadAndSaysWhatForgeDoes() throws IOException, JsonException, MetadataException {
		String text = Files.readString(Path.of("../forge/src/main/resources/fabricated-fml/platform.json"));
		Platform forge = Platform.parse(text.replace("${platform}", "47.4.32").replace("${minecraft}", "1.20.1"));
		assertEquals(Dialect.FORGE, forge.dialect());
		assertEquals("forge", forge.id());
		assertEquals("intermediary", forge.namespace());
		// Its mods name the game otherwise, so there is a table by which their jars are written again.
		assertEquals("names.txt", forge.names());
		assertEquals("META-INF/mods.toml", forge.metadataPath());
		assertEquals(Map.of("javafml", "47", "lowcodefml", "47", "minecraft", "1.0"), forge.loaders());
		// A range that only the version Forge also counts as is in.
		assertTrue(forge.inRange("mod", "forge", "[47.1,47.2)", "47.4.32"));
		assertFalse(forge.inRange("mod", "forge", "[48,)", "47.4.32"));
		assertEquals("0.11.0", forge.loaderFor(forge.defaultMixin()));
		assertTrue(forge.isClientOnly("net/minecraft/client/main/Main"));
		assertFalse(forge.isClientOnly("net/minecraftforge/common/MinecraftForge"));
		assertTrue(forge.unsupported().containsKey("META-INF/coremods.json"));
	}
}
