package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Releases;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/**
 * Jars made to harm the launch, as {@link Discovery} meets them: each is refused with a reason, in bounded time and memory,
 * the other mods are still there and nothing is written outside the cache.
 */
class HostileJarTest {
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";
	private static final Duration PATIENCE = Duration.ofSeconds(60);

	@TempDir
	Path folder;
	private TranslationCache cache;
	private Discovery discovery;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
	}

	private static TestJars mod(String id, String more) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, more));
	}

	private static TestJars toml(String text) {
		return TestJars.create().text(TestPlatform.METADATA, text);
	}

	private static String entry(String artifact, String path) {
		return "{\"identifier\": {\"group\": \"lib\", \"artifact\": \"" + artifact
				+ "\"}, \"version\": {\"range\": \"[1,)\", \"artifactVersion\": \"1.0\"}, \"path\": \"" + path + "\"}";
	}

	private static String list(String... entries) {
		return "{\"jars\": [" + String.join(",", entries) + "]}";
	}

	private void add(String name, byte[] jar) throws IOException {
		Path file = Files.write(folder.resolve(name), jar);
		assertTimeoutPreemptively(PATIENCE, () -> discovery.add(file));
	}

	private List<String> ids() {
		return discovery.mods().stream().map(mod -> mod.file().first().id()).toList();
	}

	private String reason(String file) {
		return discovery.refused().stream().filter(refused -> refused.file().equals(file)).map(Discovery.Refused::reason).findFirst()
				.orElseThrow(() -> new AssertionError(file + " is not refused: " + discovery.refused() + ", mods " + ids()));
	}

	/** The jar is refused with a reason that says this, and one that is fine still loads. */
	private void refused(byte[] jar, String says) throws IOException {
		add("hostile.jar", jar);
		assertTrue(reason("hostile.jar").contains(says), reason("hostile.jar"));
		assertEquals(List.of(), ids());
		add("fine.jar", mod("fine", "").toBytes());
		assertEquals(List.of("fine"), ids());
	}

	/** Every file below the test's folder that isn't the cache's or a jar the test put there. */
	private List<Path> strays() throws IOException {
		try (Stream<Path> files = Files.walk(folder)) {
			return files.filter(Files::isRegularFile).filter(file -> !file.startsWith(folder.resolve("game/.fabricated-fml")))
					.filter(file -> !file.getParent().equals(folder) || !file.toString().endsWith(".jar")).toList();
		}
	}

	@Test
	void entryNamesThatLeaveTheJarAreRefused() throws IOException {
		for (String name : new String[] {"../../evil", "/etc/evil", "C:/evil", "a\\..\\evil"}) {
			add("hostile.jar", mod("evil", "").text(name, "x").toBytes());
			assertEquals(List.of(), ids(), name);
		}
		assertEquals(4, discovery.refused().size());
		assertEquals(List.of(), strays());
	}

	@Test
	void aBundledJarsNamesAreCheckedToo() throws IOException {
		byte[] inner = TestJars.create().text("../../evil", "x").toBytes();
		refused(mod("outer", "").text(BUNDLE, list(entry("inner", "inner.jar"))).bytes("inner.jar", inner).toBytes(), "evil");
		assertTrue(reason("hostile.jar").contains("its bundled jar inner.jar can't be used: "), reason("hostile.jar"));
		assertEquals(List.of(), strays());
	}

	@Test
	void aBundledPathOutsideTheJarIsRefused() throws IOException {
		refused(mod("outer", "").text(BUNDLE, list(entry("inner", "../../evil.jar"))).toBytes(), "doesn't stay inside");
	}

	@Test
	void duplicateEntriesAreRefused() throws IOException {
		byte[] jar = mod("twice", "").text("data/one", "x").text("data/two", "y").toBytes();
		refused(renamed(jar, "data/two", "data/one"), "Duplicate entry");
	}

	/** Java tells them apart, and obfuscated mods have them. Nothing is written by an entry's name, so no file meets. */
	@Test
	void namesThatDifferInCaseAreTwoEntries() throws IOException {
		add("cased.jar", mod("cased", "").text("a/b.class", "x").text("a/B.class", "y").text("A/b.class", "z").toBytes());
		assertEquals(List.of("cased"), ids());
		assertEquals(List.of(), discovery.refused());
	}

	@Test
	void anEntryThatHoldsMoreThanItSaysIsRefused() throws IOException {
		byte[] jar = mod("liar", "").toBytes();
		refused(declaring(jar, TestPlatform.METADATA, 10), "more bytes than its header declares");
	}

	@Test
	void anEntryLargerThanAllowedIsRefused() throws IOException {
		byte[] jar = mod("big", "").text("data/big", "x").toBytes();
		refused(declaring(jar, "data/big", Integer.MAX_VALUE), "above the limit");
	}

	@Test
	void manyEntriesThatTogetherAreTooLargeAreRefused() throws IOException {
		TestJars jar = mod("many", "");
		for (int i = 0; i < 600; i++) jar.text("data/" + i, "x");
		byte[] bytes = jar.toBytes();
		for (int i = 0; i < 600; i++) bytes = declaring(bytes, "data/" + i, 1 << 20);
		refused(bytes, "uncompressed bytes");
	}

	@Test
	void tooManyEntriesAreRefused() throws IOException {
		TestJars jar = mod("crowd", "");
		for (int i = 0; i < 70_000; i++) jar.text("d/" + i, "");
		refused(jar.toBytes(), "more than 65536 entries");
	}

	@Test
	void aCompressionBombIsRefused() throws IOException {
		refused(mod("bomb", "").bytes("data/zeros", new byte[16 << 20]).toBytes(), "compression ratio");
		add("outer.jar", mod("outer", "").text(BUNDLE, list(entry("inner", "inner.jar")))
				.bytes("inner.jar", TestJars.create().bytes("zeros", new byte[16 << 20]).toBytes()).toBytes());
		assertTrue(reason("outer.jar").contains("compression ratio"), reason("outer.jar"));
		assertEquals(List.of("fine"), ids());
	}

	@Test
	void jarsNestedTooDeeplyAreRefused() throws IOException {
		byte[] jar = TestJars.create().text("library", "x").toBytes();
		for (int depth = 0; depth < 12; depth++) {
			jar = TestJars.create().text(BUNDLE, list(entry("deep" + depth, "inner.jar"))).bytes("inner.jar", jar).toBytes();
		}
		refused(mod("deep", "").text(BUNDLE, list(entry("deep", "inner.jar"))).bytes("inner.jar", jar).toBytes(), "deep");
	}

	/** A zip can't hold its own bytes without being built to, so the cache is told that this one does. */
	@Test
	void aJarThatBundlesItselfEnds() throws IOException {
		byte[] quine = mod("quine", "").text(BUNDLE, list(entry("self", "self.jar"))).text("self.jar", "stands for the jar itself").toBytes();
		Path file = Files.write(folder.resolve("hostile.jar"), quine);
		cache.storeNested(quine, cache.sha256(file), "self.jar");
		assertTimeoutPreemptively(PATIENCE, () -> discovery.add(file));
		assertTrue(reason("hostile.jar").contains("more than 8 deep"), reason("hostile.jar"));
	}

	@Test
	void metadataTooLargeToBeRealIsRefusedUnread() throws IOException {
		String padding = "# " + "x".repeat(1000) + "\n";
		byte[] jar = toml(TestPlatform.toml("big", "") + padding.repeat(5000)).toBytes();
		add("hostile.jar", stored(jar));
		assertTrue(reason("hostile.jar").contains("are read of its kind"), reason("hostile.jar"));
		add("list.jar", stored(mod("list", "").text(BUNDLE, "{\"jars\": []" + " ".repeat(5 << 20) + "}").toBytes()));
		assertTrue(reason("list.jar").contains("are read of its kind"), reason("list.jar"));
	}

	@Test
	void deeplyNestedTomlIsRefused() throws IOException {
		refused(toml("x = " + "[".repeat(200_000) + "]".repeat(200_000)).toBytes(), "nests values too deeply");
	}

	@Test
	void deeplyNestedKeysAreRefused() throws IOException {
		refused(toml("a.".repeat(300_000) + "a = 1\n").toBytes(), "mods.toml");
		add("table.jar", toml("[" + "a.".repeat(300_000) + "a]\n").toBytes());
		assertTrue(reason("table.jar").contains("mods.toml"), reason("table.jar"));
	}

	@Test
	void hugeNumbersAndEndlessStringsAreRefused() throws IOException {
		refused(toml("x = " + "9".repeat(1_000_000)).toBytes(), "mods.toml");
		add("string.jar", toml("x = \"" + "y".repeat(1_000_000)).toBytes());
		assertTrue(reason("string.jar").contains("mods.toml"), reason("string.jar"));
		add("number.jar", mod("number", "").text(BUNDLE, "{\"jars\": " + "9".repeat(1_000_000) + "}").toBytes());
		assertTrue(reason("number.jar").contains("too long"), reason("number.jar"));
		add("json.jar", mod("json", "").text(BUNDLE, "{\"jars\": [\"" + "y".repeat(1_000_000)).toBytes());
		assertTrue(reason("json.jar").contains("Unterminated"), reason("json.jar"));
		add("deep.jar", mod("deepjson", "").text(BUNDLE, "[".repeat(500_000)).toBytes());
		assertTrue(reason("deep.jar").contains("nesting"), reason("deep.jar"));
	}

	@Test
	void aVersionOfPlaceholdersThatNeverCloseIsRefused() throws IOException {
		refused(toml("license = \"MIT\"\n[[mods]]\nmodId = \"loop\"\nversion = \"1" + "${]".repeat(300_000) + "\"\n").toBytes(), "too long");
	}

	@Test
	void aVersionThatGrowsWithoutEndIsRefused() throws IOException {
		String text = "license = \"MIT\"\n[properties]\nx = \"" + "9".repeat(400_000) + "\"\n[[mods]]\nmodId = \"grow\"\nversion = \""
				+ "${file.x}".repeat(20_000) + "\"\n";
		refused(toml(text).toBytes(), "too long");
	}

	/** Comparing two such versions recurses once for each part, and Mixin's are compared before anything else is looked at. */
	@Test
	void aMixinVersionTooLongToCompareIsRefused() throws IOException {
		refused(mod("levels", "[[mixins]]\nconfig = \"a.json\"\nbehaviorVersion = \"1" + "-1".repeat(200_000) + "\"").toBytes(), "too long");
	}

	private Resolution resolve() {
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), Map.of("javafml", "3"));
		List<Candidate> candidates = discovery.mods().stream().map(ModJar::candidate).toList();
		return assertTimeoutPreemptively(PATIENCE, () -> Resolver.resolve(candidates, Map.of(), environment, Releases.of(candidates)));
	}

	private static String needs(String owner, String id, String range) {
		return "[[dependencies." + owner + "]]\nmodId = \"" + id + "\"\nversionRange = \"" + range + "\"\n";
	}

	/** A range is put into words for the reason whether or not it parses. */
	@Test
	void aRangeOfMostlySpacesIsPutIntoWordsAtOnce() throws IOException {
		StringBuilder many = new StringBuilder();
		for (int i = 0; i < 2000; i++) many.append(needs("spaces", "absent" + i, "[" + " ".repeat(240) + "1 2 3)"));
		add("spaces.jar", mod("spaces", many.toString()).toBytes());
		add("fine.jar", mod("fine", "").toBytes());
		Resolution resolution = resolve();
		assertEquals(List.of("fine.jar"), resolution.loaded().stream().map(candidate -> candidate.source()).toList());
		assertTrue(resolution.disabled().get(0).reason().contains("absent"), resolution.disabled().get(0).reason());
	}

	@Test
	void thousandsOfDependenciesAreDecidedInBoundedTime() throws IOException {
		StringBuilder many = new StringBuilder();
		for (int i = 0; i < 6000; i++) many.append(needs("greedy", "absent" + i, "[1,),[0,1)"));
		for (int i = 0; i < 2000; i++) many.append(needs("greedy", "testplatform", "(,1.0],[2.0,)"));
		add("greedy.jar", mod("greedy", many.toString()).toBytes());
		add("fine.jar", mod("fine", "").toBytes());
		Resolution resolution = resolve();
		assertEquals(List.of("fine.jar"), resolution.loaded().stream().map(candidate -> candidate.source()).toList());
		assertEquals(1, resolution.disabled().size());
	}

	/** A range that ends in {@code )} opens a bracket in a string, which nests nothing. */
	@Test
	void manyOpenEndedRangesAreNotNesting() throws IOException {
		StringBuilder text = new StringBuilder("# " + "[{".repeat(100) + " in a comment\n");
		for (int i = 0; i < 100; i++) text.append(needs("many", "testplatform", "[1,)"));
		text.append("description = '''\n").append("[{".repeat(100)).append("'''\n");
		add("many.jar", mod("many", text.toString()).toBytes());
		assertEquals(List.of("many"), ids(), discovery.refused().toString());
	}

	@Test
	void endlessListsOfMixinConfigsAreRefused() throws IOException {
		add("some.jar", mod("some", "[[mixins]]\nconfig = \"a.json\"\n".repeat(256)).toBytes());
		add("many.jar", mod("many", "[[mixins]]\nconfig = \"a.json\"\n".repeat(257)).toBytes());
		assertEquals(List.of("some"), ids());
		assertTrue(discovery.refused().get(0).reason().contains("more than 256 mixins"), discovery.refused().toString());
	}

	/** The same dependency again and again takes a few kilobytes of the jar. */
	@Test
	void oneDependencyListedAgainAndAgainIsDecidedAtOnce() throws IOException {
		add("greedy.jar", mod("greedy", "dependencies.greedy = [" + "{modId=\"q\"},".repeat(80_000) + "]").toBytes());
		add("fine.jar", mod("fine", "").toBytes());
		Resolution resolution = resolve();
		assertEquals(List.of("fine.jar"), resolution.loaded().stream().map(candidate -> candidate.source()).toList());
	}

	/** Names find a folder of the same name too. */
	@Test
	void aFolderIsNoMetadata() throws IOException {
		Path folderOnly = Files.write(folder.resolve("folder.jar"), TestJars.create().bytes(TestPlatform.METADATA + "/", new byte[0]).toBytes());
		assertFalse(Discovery.isCandidate(folderOnly, TestPlatform.PLATFORM));
		discovery.add(folderOnly);
		assertEquals(List.of("folder.jar"), discovery.refused().stream().map(Discovery.Refused::file).toList());
		Path hidden = Files.write(folder.resolve("hidden.jar"), mod("hidden", "").bytes("fabric.mod.json/", new byte[0]).toBytes());
		assertTrue(Discovery.isCandidate(hidden, TestPlatform.PLATFORM));
	}

	/** A jar listed a thousand times is read a thousand times, so what is kept of it counts each time. */
	@Test
	void aBundledDescriptionListedAgainAndAgainIsRefused() throws IOException {
		byte[] wordy = mod("wordy", "description = \"" + "x".repeat(500_000) + "\"").toBytes();
		add("few.jar", mod("few", "").text(BUNDLE, "{\"jars\": [" + String.join(",", Collections.nCopies(5, entry("a", "in.jar"))) + "]}").bytes("in.jar", wordy).toBytes());
		assertEquals(List.of(), discovery.refused());
		add("many.jar", mod("many", "").text(BUNDLE, "{\"jars\": [" + String.join(",", Collections.nCopies(1000, entry("a", "in.jar"))) + "]}").bytes("in.jar", wordy).toBytes());
		assertTrue(discovery.refused().get(0).reason().contains("descriptions of the jars it bundles are too long"), discovery.refused().toString());
	}

	/** All bundled jars are open at once while the mods are checked, each with the names of its files. */
	@Test
	void bundledJarsWithMoreFilesThanAnyRealOnesAreRefused() throws IOException {
		TestJars jar = mod("full", "");
		List<String> listed = new ArrayList<>();
		for (int number = 0; number < 5; number++) {
			TestJars library = TestJars.create();
			for (int i = 0; i < 60_000; i++) library.bytes(number + "/" + i, new byte[0]);
			jar.bytes("lib" + number + ".jar", library.toBytes());
			listed.add(entry("lib" + number, "lib" + number + ".jar"));
		}
		refused(jar.text(BUNDLE, list(listed.toArray(String[]::new))).toBytes(), "hold too many files");
	}

	/** The list of an open jar's files stays in memory, whatever is in it, and so do those of all jars around it. */
	@Test
	void bundledJarsWithLongListsOfFilesAreRefused() throws IOException {
		TestJars jar = mod("wide", "");
		List<String> listed = new ArrayList<>();
		Random random = new Random(3);
		for (int number = 0; number < 20; number++) {
			TestJars library = TestJars.create();
			for (int i = 0; i < 1000; i++) library.bytes(new BigInteger(4500, random).toString(32), new byte[0]);
			jar.bytes("lib" + number + ".jar", library.toBytes());
			listed.add(entry("lib" + number, "lib" + number + ".jar"));
		}
		refused(jar.text(BUNDLE, list(listed.toArray(String[]::new))).toBytes(), "hold too many files");
	}

	/** Each gets its lines in the report, with the same long reason. */
	@Test
	void moreModsThanAnyRealJarHasAreRefused() throws IOException {
		StringBuilder more = new StringBuilder();
		for (int i = 0; i < 600; i++) more.append("[[mods]]\nmodId = \"m").append(i).append("\"\n");
		add("some.jar", mod("some", more.toString()).toBytes());
		assertEquals(601, discovery.mods().get(0).file().mods().size());
		TestJars jar = mod("many", more.toString()).text(BUNDLE, list(entry("a", "in.jar"))).bytes("in.jar", mod("inner", more.toString()).toBytes());
		add("many.jar", jar.toBytes());
		assertTrue(reason("many.jar").contains("more than 1024 mods"), reason("many.jar"));
		assertEquals(List.of("some.jar"), discovery.mods().stream().map(mod -> mod.candidate().source()).toList());
	}

	/** Written out, a table takes the square of its depth, and a dotted key nests as deep as it has parts. */
	@Test
	void tablesInPlaceOfTextsAreRefused() throws IOException {
		String deep = "{a" + ".a".repeat(5000) + " = 1}";
		String many = "[\"a\"" + ("," + deep).repeat(90) + "]";
		refused(mod("listed", "[[mixins]]\nconfig = \"a.json\"\nrequiredMods = " + many).toBytes(), "is no text");
		for (String value : new String[] { many, deep, "[]" }) {
			String name = "property" + value.length() + ".jar";
			add(name, toml("license = \"MIT\"\nproperties.p = " + value + "\n[[mods]]\nmodId = \"prop\"\nversion = \"1${file.p}\"\n").toBytes());
			assertTrue(reason(name).contains("names a property that is no text"), reason(name));
		}
		add("number.jar", toml("license = \"MIT\"\nproperties.p = 7\n[[mods]]\nmodId = \"prop\"\nversion = \"1${file.p}\"\n").toBytes());
		assertEquals("17", discovery.mods().get(discovery.mods().size() - 1).file().first().version());
	}

	@Test
	void aManifestWithoutEndNamesNoVersion() throws IOException {
		StringBuilder manifest = new StringBuilder("Manifest-Version: 1.0\nImplementation-Version: 7\n");
		for (int i = 0; i < 900; i++) manifest.append("A").append(i).append(": ").append("x".repeat(80)).append("\n");
		add("long.jar", toml("license = \"MIT\"\n[[mods]]\nmodId = \"long\"\nversion = \"${file.jarVersion}\"\n")
				.text("META-INF/MANIFEST.MF", manifest.toString()).toBytes());
		assertEquals(List.of("long"), ids(), discovery.refused().toString());
		assertNotEquals("7", discovery.mods().get(0).file().first().version());
	}

	/** Its bundled jars would be kept for the jar that was there before. */
	@Test
	void aJarReplacedAfterItWasHashedIsRefused() throws IOException {
		Path jar = Files.write(folder.resolve("swapped.jar"), mod("swapped", "").toBytes());
		String before = cache.sha256(jar);
		Files.write(jar, mod("other", "").toBytes());
		discovery.add(jar, before);
		assertEquals(List.of(), ids());
		assertTrue(discovery.refused().get(0).reason().contains("changed"), discovery.refused().toString());
	}

	/** A signed jar's manifest names every entry, after the section that names the version. Java takes up to 16 MB of it. */
	@Test
	void ofAHugeManifestOnlyTheFirstSectionIsParsed() throws IOException {
		String manifest = "Manifest-Version: 1.0\nImplementation-Version: 7\n\n" + sections(90_000, 64);
		Path jar = Files.write(folder.resolve("signed.jar"), stored(toml("license = \"MIT\"\n[[mods]]\nmodId = \"signed\"\nversion = \"${file.jarVersion}\"\n")
				.text("META-INF/MANIFEST.MF", manifest).toBytes()));
		assertTimeoutPreemptively(Duration.ofSeconds(8), () -> discovery.add(jar));
		assertEquals(List.of("signed"), ids());
		assertEquals("7", discovery.mods().get(0).file().first().version());
	}

	private static String sections(int count, int digest) {
		return IntStream.range(0, count).mapToObj(i -> "Name: assets/signed/textures/block/texture_number_" + i + ".png\nSHA-Digest: " + "x".repeat(digest) + "\n\n")
				.collect(Collectors.joining());
	}

	/** Java's class loader finds nothing in such a jar. */
	@Test
	void aManifestThatIsTooLongForJavaIsRefused() throws IOException {
		refused(stored(mod("signed", "").text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n\n" + sections(40_000, 420)).toBytes()),
				"Java can't make sense of its META-INF/MANIFEST.MF");
	}

	/** Each alone costs little enough. */
	@Test
	void manyBundledJarsWithClassPathsAreRefused() throws IOException {
		String[] entries = new String[20];
		TestJars suite = mod("suite", "");
		for (int i = 0; i < entries.length; i++) {
			entries[i] = entry("part" + i, "part" + i + ".jar");
			suite.bytes("part" + i + ".jar", mod("part" + i, "").text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nClass-Path: a/ b/ c/ d/\n").toBytes());
		}
		suite.text(BUNDLE, list(entries));
		refused(suite.toBytes(), "its manifest and those of the jars it bundles would cost Java too much time and memory");
	}

	@Test
	void idsWithControlCharactersAreRefusedOnOneLine() throws IOException {
		refused(toml("license = \"MIT\"\n[[mods]]\nmodId = \"bad\\n[LOADED] forged\\u0007\"\n").toBytes(), "no valid mod id");
		String reason = reason("hostile.jar");
		assertTrue(reason.chars().noneMatch(Character::isISOControl), reason);
	}

	@Test
	void idsOfWhatIsThereAlreadyAreLeftOut() throws IOException {
		for (String id : new String[] {"fabricated.fml", "minecraft", "java", "fabricloader", "testplatform", "fabric.api",
				"fabricated.fml.libraries"}) {
			add(id + ".jar", mod(id, "").toBytes());
		}
		add("second.jar", toml(TestPlatform.toml("innocent", "") + "[[mods]]\nmodId = \"minecraft\"\n").toBytes());
		add("fine.jar", mod("fine", "").toBytes());
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of("fabric-api", "1.0"),
				Map.of("javafml", "3"));
		List<Candidate> candidates = discovery.mods().stream().map(ModJar::candidate).toList();
		Resolution resolution = Resolver.resolve(candidates, Map.of(), environment, Releases.of(candidates));
		assertEquals(List.of("fine.jar"), resolution.loaded().stream().map(candidate -> candidate.source()).toList());
		assertEquals(8, resolution.disabled().size());
	}

	/** Players link their mods folder to jars kept elsewhere; the jar is read through the link and left as it is. */
	@Test
	void aLinkedJarIsAJar() throws IOException {
		byte[] jar = mod("linked", "").toBytes();
		Path elsewhere = Files.createDirectory(folder.resolve("elsewhere"));
		Path target = Files.write(elsewhere.resolve("real.jar"), jar);
		Path link = Files.createSymbolicLink(folder.resolve("link.jar"), target);
		discovery.add(link);
		assertEquals(List.of("linked"), ids());
		assertArrayEquals(jar, Files.readAllBytes(target));
		try (Stream<Path> files = Files.list(elsewhere)) {
			assertEquals(List.of(target), files.toList());
		}
	}

	/** Whatever a damaged or made-up jar makes the zip reader throw ends with that jar. */
	@Test
	void noDamagedJarStopsTheLaunch() throws IOException {
		byte[] whole = mod("torn", "").text(BUNDLE, list(entry("inner", "inner.jar")))
				.bytes("inner.jar", TestJars.create().text("a", "b").toBytes()).text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n").toBytes();
		Path file = folder.resolve("torn.jar");
		Random random = new Random(7);
		assertTimeoutPreemptively(PATIENCE, () -> {
			for (int i = 0; i < 4000; i++) {
				byte[] data = whole.clone();
				for (int change = random.nextInt(4); change >= 0; change--) data[random.nextInt(data.length)] = (byte) random.nextInt(256);
				Files.write(file, data);
				if (Discovery.isCandidate(file, TestPlatform.PLATFORM)) {
					new Discovery(TestPlatform.PLATFORM, cache).add(file);
				}
				Discovery.alsoFor(file, TestPlatform.PLATFORM);
			}
		});
		assertFalse(Files.exists(folder.resolve("game/evil")));
	}

	/** The jar with an entry's name changed for another of the same length, in the local and the central header. */
	static byte[] renamed(byte[] jar, String from, String to) {
		byte[] data = jar.clone();
		byte[] old = from.getBytes(StandardCharsets.UTF_8);
		byte[] made = to.getBytes(StandardCharsets.UTF_8);
		assertEquals(old.length, made.length);
		for (int at = 0; at + old.length <= data.length; at++) {
			if (java.util.Arrays.equals(data, at, at + old.length, old, 0, old.length)) System.arraycopy(made, 0, data, at, made.length);
		}
		return data;
	}

	/** The jar with another uncompressed size written in an entry's central header, which is what is read. */
	static byte[] declaring(byte[] jar, String name, int size) {
		byte[] data = jar.clone();
		ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		byte[] wanted = name.getBytes(StandardCharsets.UTF_8);
		for (int at = 0; at + 46 + wanted.length <= data.length; at++) {
			if (buffer.getInt(at) != 0x02014b50 || buffer.getShort(at + 28) != wanted.length
					|| !java.util.Arrays.equals(data, at + 46, at + 46 + wanted.length, wanted, 0, wanted.length)) continue;
			buffer.putInt(at + 24, size);
			return data;
		}
		throw new AssertionError(name + " is not in the jar");
	}

	/** The jar written again without compression, so that no ratio stands in the way of its size. */
	private static byte[] stored(byte[] jar) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
			for (java.util.zip.ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
				files.put(entry.getName(), in.readAllBytes());
			}
		}
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter.write(out, files);
		return out.toByteArray();
	}
}
