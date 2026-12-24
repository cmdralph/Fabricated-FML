package io.github.cmdralph.fabricatedfml.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ModsTomlParserTest {
	private static final String SMALL = "license='MIT'\n[[mods]]\nmodId='small'\n";

	private static String refusal(String text) {
		return assertThrows(MetadataException.class, () -> ModsTomlParser.parse(text, null)).getMessage();
	}

	@Test
	void readsAFullFile() throws MetadataException {
		ModFile file = ModsTomlParser.parse("""
				modLoader="javafml"
				loaderVersion="[1,)"
				license="MIT"
				[[mods]]
				modId="example"
				version="${file.jarVersion}"
				displayName="Example"
				[[mixins]]
				config="example.mixins.json"
				requiredMods=["other"]
				behaviorVersion="0.17.1"
				[[mixins]]
				config="plain.mixins.json"
				[[accessTransformers]]
				file="META-INF/other.cfg"
				[[dependencies.example]]
				modId="neoforge"
				versionRange="[26.3.0,)"
				ordering="AFTER"
				[[dependencies.example]]
				modId="other"
				type="optional"
				side="CLIENT"
				""", "1.2.3");
		assertEquals("1.2.3", file.first().version());
		assertEquals(List.of("other"), file.mixins().get(0).requiredMods());
		assertEquals("0.17.1", file.mixins().get(0).behaviorVersion());
		assertNull(file.mixins().get(1).behaviorVersion());
		assertEquals(List.of("META-INF/other.cfg"), file.accessTransformers());
		ModFile.Dependency platform = file.first().dependencies().get(0);
		assertEquals(ModFile.Type.REQUIRED, platform.type());
		assertEquals(ModFile.Ordering.AFTER, platform.ordering());
		ModFile.Dependency other = file.first().dependencies().get(1);
		assertEquals(ModFile.Type.OPTIONAL, other.type());
		assertTrue(other.side().includes(true));
		assertTrue(!other.side().includes(false));
	}

	@Test
	void fillsInThePlatformsDefaults() throws MetadataException {
		ModFile file = ModsTomlParser.parse(SMALL, null);
		assertEquals("javafml", file.loader());
		assertEquals("small", file.first().name());
		assertEquals("1", file.first().version());
		assertEquals(List.of(ModsTomlParser.DEFAULT_ACCESS_TRANSFORMER), file.accessTransformers());
	}

	/** Two mods of one id would each be given every dependency of that id: thousands of each must not be read first. */
	@Test
	void aModIdDeclaredTwiceEndsTheReading() {
		String text = "license='MIT'\n" + "[[mods]]\nmodId='small'\n".repeat(5000) + "[[dependencies.small]]\nmodId='x'\n".repeat(5000);
		assertTrue(refusal(text).contains("twice"));
	}

	@Test
	void refusesWhatThePlatformRefuses() {
		assertTrue(refusal("[[mods]]\nmodId='small'").contains("license"));
		assertTrue(refusal("license='MIT'").contains("no mod"));
		assertTrue(refusal("license='MIT'\n[[mods]]\nversion='1'").contains("modId"));
		assertTrue(refusal("license='MIT'\n[[mods]]\nmodId='Bad-Id'").contains("Bad-Id"));
		assertTrue(refusal(SMALL + "version='v1'").contains("start with a number"));
		assertTrue(refusal(SMALL + "[[mods]]\nmodId='small'").contains("twice"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmodId='x'\ntype='sometimes'").contains("sometimes"));
		assertTrue(refusal("loaderVersion='1'\n" + SMALL).contains("modLoader"));
	}

	@Test
	void hostileTextIsRefusedNotFatal() {
		assertTrue(refusal("a=" + "[".repeat(100_000)).contains("deeply"));
		assertTrue(refusal("#" + "x".repeat(1 << 20)).contains("1 MiB"));
		assertTrue(refusal("license=").contains("can't be read"));
		assertTrue(refusal("license='MIT'\nmods=3").contains("no table"));
		assertTrue(refusal("license=3\n[[mods]]\nmodId='small'").contains("no text"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"[1,2)|1.5|true|1 or later, before 2", "[1,2)|2|false|1 or later, before 2", "(,2]|2|true|up to 2",
			"[26.3.0,)|26.3.0.119|true|26.3.0 or later", "[26.4.1,)|26.4.1.4-beta|true|26.4.1 or later", "[1.0]|1.1|false|1.0",
			"(1,)|1|false|later than 1", "''|3|true|any version"})
	void ranges(String range, String version, boolean matches, String words) throws MetadataException {
		assertEquals(matches, Versions.matches(range, version));
		assertEquals(words, Versions.describe(range));
	}

	@Test
	void aBrokenRangeIsRefused() {
		assertThrows(MetadataException.class, () -> Versions.matches("[1,2", "1"));
	}

	/** NeoForge only shows these in its list of mods, and passes over the empty parts of a path. */
	@Test
	void whatNeoForgeTakesIsTaken() throws MetadataException {
		ModFile file = ModsTomlParser.parse("accessTransformers=[{file='/META-INF\\\\a.cfg'}, {file='META-INF//b.cfg'}]\n" + SMALL
				+ "authors=['Ann', 'Bo']\ndisplayURL=1", null);
		assertEquals("Ann, Bo", file.first().authors());
		assertEquals("1", file.first().url());
		assertEquals(List.of("META-INF/a.cfg", "META-INF/b.cfg"), file.accessTransformers());
	}
}
