package io.github.cmdralph.fabricatedfml.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;

class DialectTest {
	private static Manifest manifest(String text) throws IOException {
		return new Manifest(new ByteArrayInputStream(("Manifest-Version: 1.0\n" + text).getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void forgeAlsoKnowsLanguageProvidersAsAJarType() {
		assertEquals(Dialect.NEOFORGE.jarTypes().size() + 1, Dialect.FORGE.jarTypes().size());
		assertTrue(Dialect.FORGE.jarTypes().contains("LANGPROVIDER"));
		assertTrue(Dialect.FORGE.isPluginType("LANGPROVIDER"));
		assertTrue(Dialect.FORGE.isPluginType("LIBRARY"));
		assertTrue(Dialect.NEOFORGE.isPluginType("LIBRARY"));
		assertFalse(Dialect.NEOFORGE.isPluginType("LANGPROVIDER"));
		assertFalse(Dialect.FORGE.isPluginType("GAMELIBRARY"));
		assertFalse(Dialect.FORGE.isPluginType(null));
		assertFalse(Dialect.FORGE.mixesFrom("LANGPROVIDER"));
		assertTrue(Dialect.FORGE.mixesFrom("GAMELIBRARY"));
		assertTrue(Dialect.NEOFORGE.mixesFrom("LIBRARY"));
	}

	@Test
	void forgeTakesALanguagesVersionFromItsPackageThenTheJarThenItsOwnMajorVersion() throws IOException {
		Manifest both = manifest("Implementation-Version: 2\n\nName: a/b/\nImplementation-Version: 3\n");
		assertEquals("3", Dialect.FORGE.languageVersion(both, "a.b.Language", "47.4.32"));
		assertEquals("2", Dialect.FORGE.languageVersion(both, "a.other.Language", "47.4.32"));
		assertEquals("2", Dialect.FORGE.languageVersion(manifest("Implementation-Version: 2\n\nName: a/b/\nSealed: true\n"), "a.b.Language", "47.4.32"));
		assertEquals("47", Dialect.FORGE.languageVersion(manifest(""), "a.b.Language", "47.4.32"));
		assertEquals("47", Dialect.FORGE.languageVersion(null, "Language", "47"));
	}

	@Test
	void neoForgeTakesTheJarsVersionOnly() throws IOException {
		Manifest both = manifest("Implementation-Version: 2\n\nName: a/b/\nImplementation-Version: 3\n");
		assertEquals("2", Dialect.NEOFORGE.languageVersion(both, "a.b.Language", "26.3.0"));
		assertNull(Dialect.NEOFORGE.languageVersion(null, "a.b.Language", "26.3.0"));
	}

	@Test
	void neoForgesDialectReadsAsItsParserDoes() throws MetadataException {
		String text = "license='MIT'\n[[mods]]\nmodId='small'\nversion='${file.jarVersion}'";
		Attributes manifest = new Attributes();
		manifest.put(Attributes.Name.IMPLEMENTATION_VERSION, "4");
		manifest.putValue("MixinConfigs", "a.json");
		ModFile file = Dialect.NEOFORGE.parse(text, manifest, name -> true, new Dialect.Game("26.3", "26.3.0", "25"));
		assertEquals(ModsTomlParser.parse(text, "4"), file);
		assertEquals(List.of(), file.mixins());
		assertFalse(file.clientSideOnly());
	}
}
