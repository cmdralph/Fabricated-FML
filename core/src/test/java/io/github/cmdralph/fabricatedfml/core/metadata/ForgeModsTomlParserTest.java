package io.github.cmdralph.fabricatedfml.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ForgeModsTomlParserTest {
	private static final Dialect.Game GAME = new Dialect.Game("1.20.1", "47.4.32", "17.0.9");
	private static final String HEAD = "modLoader='javafml'\nloaderVersion='[47,)'\nlicense='MIT'\n";
	private static final String SMALL = HEAD + "[[mods]]\nmodId='small'\n";
	private static final String DEFAULT_AT = ModsTomlParser.DEFAULT_ACCESS_TRANSFORMER;

	private static Attributes manifest(String... pairs) {
		Attributes attributes = new Attributes();
		for (int i = 0; i < pairs.length; i += 2) attributes.putValue(pairs[i], pairs[i + 1]);
		return attributes;
	}

	private static ModFile parse(String text, Attributes manifest, String... files) throws MetadataException {
		return Dialect.FORGE.parse(text, manifest, Set.of(files)::contains, GAME);
	}

	private static ModFile parse(String text) throws MetadataException {
		return parse(text, null);
	}

	private static String refusal(String text) {
		return assertThrows(MetadataException.class, () -> parse(text)).getMessage();
	}

	@Test
	void aFullFileIsReadWithItsManifest() throws MetadataException {
		ModFile file = parse("""
				modLoader="lowcodefml"
				loaderVersion="[47,)"
				license="MIT"
				clientSideOnly=true
				logoFile="all.png"
				accessTransformers=["META-INF/a.cfg", "/META-INF\\\\b.cfg", "META-INF//c.cfg"]
				[[mods]]
				modId="example"
				version="${file.jarVersion}"
				displayName="Example"
				[[mods]]
				modId="second"
				logoFile="own.png"
				[[mixins]]
				config="ignored.mixins.json"
				[[dependencies.example]]
				modId="forge"
				mandatory=true
				versionRange="[47,)"
				ordering="AFTER"
				[[dependencies.example]]
				modId="other"
				mandatory=false
				side="CLIENT"
				""", manifest("Implementation-Version", "1.2.3", "MixinConfigs", "a.mixins.json, b.mixins.json,a.mixins.json,gone.json,x.txt"),
				"a.mixins.json", "b.mixins.json", "x.txt");
		assertEquals("lowcodefml", file.loader());
		assertEquals("[47,)", file.loaderVersion());
		assertEquals("1.2.3", file.first().version());
		assertTrue(file.clientSideOnly());
		assertNull(file.refusal());
		assertEquals(List.of("META-INF/a.cfg", "META-INF/b.cfg", "META-INF/c.cfg"), file.accessTransformers());
		assertEquals(List.of("a.mixins.json", "b.mixins.json"), file.mixins().stream().map(ModFile.MixinConfig::config).toList());
		assertEquals(List.of("all.png", "own.png"), file.mods().stream().map(ModFile.Mod::logo).toList());
		ModFile.Dependency forge = file.first().dependencies().get(0);
		assertEquals(ModFile.Type.REQUIRED, forge.type());
		assertEquals(ModFile.Ordering.AFTER, forge.ordering());
		assertEquals(ModFile.Side.BOTH, forge.side());
		ModFile.Dependency other = file.first().dependencies().get(1);
		assertEquals(ModFile.Type.OPTIONAL, other.type());
		assertEquals(ModFile.Ordering.NONE, other.ordering());
		assertEquals(ModFile.Side.CLIENT, other.side());
		assertEquals("", other.range());
	}

	@Test
	void theDefaultsAreForges() throws MetadataException {
		ModFile file = parse(SMALL);
		assertEquals("1", file.first().version());
		assertEquals("small", file.first().name());
		assertEquals(List.of(), file.accessTransformers());
		assertEquals(List.of(), file.mixins());
		assertEquals(false, file.clientSideOnly());
	}

	@Test
	void aMissingListOfAccessTransformersMeansTheDefaultFileIfItIsThereAndAnEmptyOneMeansNone() throws MetadataException {
		assertEquals(List.of(DEFAULT_AT), parse(SMALL, null, DEFAULT_AT).accessTransformers());
		assertEquals(List.of(), parse("accessTransformers=[]\n" + SMALL, null, DEFAULT_AT).accessTransformers());
	}

	/** Forge only shows these in its list of mods, whatever their type is. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"authors=['Ann', 'Bo']|Ann, Bo", "authors=3|3", "authors=[]|''", "authors='Ann'|Ann"})
	void authorsOfAnyTypeAreShownAsText(String line, String shown) throws MetadataException {
		assertEquals(shown, parse(SMALL + line).first().authors());
	}

	@Test
	void anAddressToShowMayBeOfAnyType() throws MetadataException {
		assertEquals("a, b", parse(SMALL + "displayURL=['a', 'b']").first().url());
		assertEquals("1", parse(SMALL + "displayURL=1").first().url());
	}

	/** The jar's file system resolves them. */
	@Test
	void anAccessTransformersPathMayGoThroughOtherFolders() throws MetadataException {
		assertEquals(List.of("META-INF/a.cfg", "META-INF/b.cfg", "c.cfg"),
				parse("accessTransformers=['META-INF/./a.cfg', 'META-INF/x/../b.cfg', 'x\\..\\c.cfg']\n" + SMALL).accessTransformers());
		assertTrue(refusal("accessTransformers=['../a.cfg']\n" + SMALL).contains("leads out of the jar"));
		assertTrue(refusal("accessTransformers=['a/../../b.cfg']\n" + SMALL).contains("leads out of the jar"));
	}

	/** Forge stops the game for each of these. */
	@ParameterizedTest
	@ValueSource(strings = {"%s[[features.small]]\njavaVersion='[99,)'", "%s[features]\nsmall='x'", "%s[modproperties]\nsmall=1",
			"%s[[modproperties.small]]\na=1", "showAsResourcePack='yes'\n%s", "services='a.B'\n%s", "services={a=1}\n%s",
			"%s[[services]]\na=1", "%slogoBlur=1", "logoBlur='no'\n%s", "%supdateJSONURL=1", "issueTrackerURL=['a']\n%s"})
	void whatForgeCannotTakeForWhatItIsIsRefused(String text) {
		refusal(text.formatted(SMALL));
	}

	@Test
	void whatForgeCanTakeForWhatItIsIsNot() throws MetadataException {
		assertNull(parse("showAsResourcePack=true\nservices=['a.B']\nlogoBlur=false\nissueTrackerURL='u'\n" + SMALL
				+ "logoBlur=true\nupdateJSONURL='u'\n[modproperties.small]\na=1").refusal());
	}

	/** Forge logs a warning for these and takes the default. */
	@ParameterizedTest
	@ValueSource(strings = {"accessTransformers='x.cfg'\n%s", "%s[[accessTransformers]]\nfile='x.cfg'", "%s[accessTransformers]\nfile='x.cfg'"})
	void whatIsNoListOfPathsMeansTheDefaultFile(String text) throws MetadataException {
		assertEquals(List.of(DEFAULT_AT), parse(text.formatted(SMALL), null, DEFAULT_AT).accessTransformers());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"accessTransformers=[1]| no text",
			"clientSideOnly='true'| neither true nor false",
			"properties=1| no table",
			"logoFile=1| 'logoFile'"})
	void valuesOfTheWrongKindAreRefused(String line, String reason) {
		String message = refusal(line + "\n" + SMALL);
		assertTrue(message.contains(reason.strip()), message);
	}

	@Test
	void loaderAndItsVersionAndALicenseAreRequired() {
		assertTrue(refusal("loaderVersion='[47,)'\nlicense='MIT'\n[[mods]]\nmodId='small'").contains("no modLoader"));
		assertTrue(refusal("modLoader='javafml'\nlicense='MIT'\n[[mods]]\nmodId='small'").contains("no loaderVersion"));
		assertTrue(refusal("modLoader='javafml'\nloaderVersion='1'\n[[mods]]\nmodId='small'").contains("license"));
		assertTrue(refusal("modLoader='javafml'\nloaderVersion='1'\nlicense=''\n[[mods]]\nmodId='small'").contains("license"));
	}

	@Test
	void aLicenseOfSpacesIsOneToForge() throws MetadataException {
		assertEquals(" ", parse("modLoader='javafml'\nloaderVersion='1'\nlicense=' '\n[[mods]]\nmodId='small'").license());
	}

	@ParameterizedTest
	@ValueSource(strings = {"a", "has.dot", "Upper", "1st", "has-dash", "a234567890123456789012345678901234567890123456789012345678901234x"})
	void modIdsFollowForgesPattern(String id) {
		assertTrue(refusal(HEAD + "[[mods]]\nmodId='" + id + "'").contains("no valid mod id"));
	}

	@Test
	void whatForgeStopsTheGameForIsRefused() {
		assertTrue(refusal(HEAD).contains("no mod"));
		assertTrue(refusal(HEAD + "[mods]\nmodId='small'").contains("[[mods]]"));
		assertTrue(refusal(HEAD + "[[mods]]\nversion='1'").contains("modId"));
		assertTrue(refusal(SMALL + "[[mods]]\nmodId='small'").contains("twice"));
		assertTrue(refusal(SMALL + "namespace='No'").contains("namespace"));
		assertTrue(refusal(SMALL + "version='v1'").contains("start with a number"));
		assertTrue(refusal(SMALL + "[dependencies.small]\nmodId='x'\nmandatory=true").contains("[[dependencies.small]]"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmodId='x'").contains("mandatory"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmodId='x'\nmandatory='yes'").contains("neither true nor false"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmandatory=true").contains("modId"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmodId='x'\nmandatory=true\nordering='after'").contains("after"));
		assertTrue(refusal(SMALL + "[[dependencies.small]]\nmodId='x'\nmandatory=true\nside='EVERY'").contains("EVERY"));
		assertTrue(refusal("not toml [").contains("can't be read"));
	}

	/** Two mods of one id would each be given every dependency of that id: thousands of each must not be read first. */
	@Test
	void aModIdDeclaredTwiceEndsTheReading() {
		String text = HEAD + "[[mods]]\nmodId='small'\n".repeat(5000) + "[[dependencies.small]]\nmodId='x'\nmandatory=true\n".repeat(5000);
		assertTrue(refusal(text).contains("twice"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"${file.jarVersion}|3.1",
			"${global.mcVersion}-${global.forgeVersion}|1.20.1-47.4.32",
			"2.${file.minor}|2.7",
			"1-${anything}|1-anything",
			"1-${global.other}|1-${global.other}",
			"1-${global.other:-x}|1-x",
			"${file.jarVersion:-9}|3.1",
			"1.${file.gone}|1.null"})
	void placeholdersInAVersionAreFilledInAsForgeDoes(String written, String version) throws MetadataException {
		assertEquals(version, parse(HEAD + "[properties]\nminor=7\n[[mods]]\nmodId='small'\nversion='" + written + "'",
				manifest("Implementation-Version", "3.1")).first().version());
	}

	@Test
	void aJarWithoutAVersionGivesForgesWordForIt() throws MetadataException {
		assertEquals("0.0NONE", parse(SMALL + "version='${file.jarVersion}'").first().version());
	}

	@Test
	void aVersionThatGrowsOrNamesATableIsRefused() {
		assertTrue(refusal(HEAD + "[properties]\nx='" + "1".repeat(200) + "'\n[[mods]]\nmodId='small'\nversion='${file.x}${file.x}'").contains("too long"));
		assertTrue(refusal(HEAD + "[properties]\nx={}\n[[mods]]\nmodId='small'\nversion='${file.x}'").contains("no text"));
		assertTrue(refusal(SMALL + "version='" + "${".repeat(200) + "'").contains("too long"));
	}

	@Test
	void aFeatureTheGameHasLetsTheModPass() throws MetadataException {
		assertNull(parse(SMALL + "[features.small]\njavaVersion='[17,)'\nopenGLVersion='[9,)'").refusal());
		assertNull(parse(SMALL + "[features.other]\njavaVersion='[99,)'").refusal());
	}

	@Test
	void aFeatureTheGameLacksRefusesTheModsWithoutHidingThem() throws MetadataException {
		ModFile java = parse(SMALL + "[features.small]\njavaVersion='[21,)'");
		assertEquals("small needs Java 21 or later, but the game runs on Java 17.0.9", java.refusal());
		assertEquals("small", java.first().id());
		assertTrue(parse(SMALL + "[features.small]\nwarpDrive='[1,)'").refusal().contains("warpDrive"));
	}

	@Test
	void aFeatureBoundThatForgeCannotReadIsRefused() {
		assertTrue(refusal(SMALL + "[features.small]\njavaVersion=17").contains("no text"));
		assertEquals("the javaVersion that small needs is no version range", refusal(SMALL + "[features.small]\njavaVersion='[2,1]'"));
		assertTrue(refusal(SMALL + "[features.small]\njavaVersion='" + "[1,2]".repeat(100) + "'").contains("too long"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"MixinConnector|my.Connector|MixinConnector my.Connector",
			"MixinTokenProviders|my.Tokens@INIT|MixinTokenProviders",
			"MixinConfigs|a.json@INIT|with a phase"})
	void whatTheManifestAsksOfMixinThatCannotBeDoneRefusesTheMods(String key, String value, String reason) throws MetadataException {
		Attributes manifest = manifest(key, value);
		assertTrue(parse(SMALL, manifest).refusal().contains(reason), parse(SMALL, manifest).refusal());
		assertEquals(parse(SMALL, manifest).refusal(), Dialect.FORGE.manifestProblem(manifest));
		assertNull(Dialect.NEOFORGE.manifestProblem(manifest));
	}

	@Test
	void theCompatibilityLevelAsksNothing() throws MetadataException {
		assertNull(parse(SMALL, manifest("MixinCompatibilityLevel", "JAVA_8")).refusal());
		assertNull(Dialect.FORGE.manifestProblem(null));
	}

	@Test
	void aManifestCannotNameEndlessConfigs() {
		StringBuilder names = new StringBuilder();
		for (int i = 0; i < 300; i++) names.append(i).append(".json,");
		assertThrows(MetadataException.class,
				() -> Dialect.FORGE.parse(SMALL, manifest("MixinConfigs", names.toString()), name -> true, GAME));
	}
}
