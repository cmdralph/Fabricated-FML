package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class MixinConfigsTest {
	private static ModJar mod(String id, String config, String more) throws MetadataException {
		String toml = TestPlatform.toml(id, "[[mixins]]\nconfig = \"" + config + "\"\n" + more);
		Candidate candidate = new Candidate(ModsTomlParser.parse(toml, null), id + ".jar", false, id + ".jar");
		return new ModJar(candidate, Path.of(id + ".jar"), "");
	}

	private static Map<Candidate, String> unfit(ModJar... mods) {
		return MixinConfigs.unfit(List.of(mods), TestPlatform.PLATFORM, Set.of(), Map.of("fabric.json", "some_fabric_mod"), List.of("runtime.json"));
	}

	@Test
	void aConfigNameIsUsedOnce() throws MetadataException {
		ModJar first = mod("first", "a.json", "");
		ModJar second = mod("second", "a.json", "");
		ModJar fabric = mod("third", "fabric.json", "");
		ModJar ours = mod("fourth", "runtime.json", "");
		assertEquals(Map.of(second.candidate(), "its mixin config a.json has the same name as one of first"),
				MixinConfigs.clashes(List.of(first, second, fabric, ours), Set.of()));
		assertEquals(Map.of(fabric.candidate(), "its mixin config fabric.json has the same name as one of some_fabric_mod",
				ours.candidate(), "its mixin config runtime.json has the same name as one of Test Platform"), unfit(first, second, fabric, ours));
	}

	/** NeoForge passes over a config whose mods aren't there before it looks at anything else, and over a second listing. */
	@Test
	void onlyConfigsThatAreAppliedCount() throws MetadataException {
		String absent = "requiredMods = [\"absent\"]\n";
		ModJar idle = mod("idle", "a.json", absent + "behaviorVersion = \"0.16.0\"\n");
		ModJar twice = mod("twice", "a.json", "[[mixins]]\nconfig = \"a.json\"\n");
		ModJar fabric = mod("fabric", "fabric.json", absent);
		assertEquals(Map.of(), MixinConfigs.clashes(List.of(idle, twice), Set.of()));
		assertEquals(Map.of(), unfit(idle, twice, fabric));
		assertEquals(Set.of(twice.candidate()), MixinConfigs.clashes(List.of(idle, twice), Set.of("absent")).keySet());
		assertEquals(1, String.join("", FabricMetadata.write(twice.file(), TestPlatform.PLATFORM, null, Set.of())).split("a\\.json", -1).length - 1);
	}

	@Test
	void aMixinLevelThePlatformDroppedMakesTheModUnfit() throws MetadataException {
		ModJar old = mod("old", "a.json", "behaviorVersion = \"0.16.0\"\n");
		assertEquals(Set.of(old.candidate()), unfit(old).keySet());
	}

	@Test
	void aLibrarysManifestNamesItsConfigs(@TempDir Path folder) throws IOException {
		assertEquals(List.of("a.json", "b.json"), named(folder, "MixinConfigs: a.json, b.json,absent.json,a.json\n"));
		assertEquals(List.of(), named(folder, "FMLModType: GAMELIBRARY\n"));
	}

	private static List<String> named(Path folder, String attribute) throws IOException {
		Path jar = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n" + attribute).text("a.json", "{}").text("b.json", "{}")
				.write(folder.resolve("library.jar"));
		try (SafeArchive library = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			return MixinConfigs.ofLibrary(library).stream().map(ModFile.MixinConfig::config).toList();
		}
	}
}
