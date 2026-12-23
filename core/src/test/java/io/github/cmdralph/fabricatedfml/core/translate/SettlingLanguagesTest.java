package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Which mod languages there are, settled with the mods that bring and need them. */
class SettlingLanguagesTest extends SettlingCase {
	/** A library with the language {@code kotlin} 2, and {@code classes}. */
	private static TestJars language(byte[]... classes) {
		return language("2", classes);
	}

	private static TestJars language(String version, byte[]... classes) {
		return languageExtending("api/Base", version, classes);
	}

	private static TestJars languageExtending(String superName, String version, byte[]... classes) {
		TestJars jar = library(version).text("META-INF/services/api.Language", "lang.Loader")
				.bytes("lang/Loader.class", loader("lang/Loader", superName, "kotlin", version));
		for (byte[] one : classes) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		return jar;
	}

	/** A library with a language of each name. */
	private static TestJars languages(String version, String... names) {
		TestJars jar = library(version).text("META-INF/services/api.Language", String.join("\n", names).replaceAll("(?m)^", "lang."));
		for (String name : names) jar.bytes("lang/" + name + ".class", loader("lang/" + name, "api/Base", name, version));
		return jar;
	}

	private static TestJars library(String version) {
		return TestJars.create().text("META-INF/MANIFEST.MF",
				"Manifest-Version: 1.0\r\nFMLModType: LIBRARY\r\nImplementation-Version: " + version + "\r\n\r\n");
	}

	private static byte[] loader(String type, String superName, String name, String version) {
		return TranslationFixture.type(type, superName, null, writer -> {
			constructor(writer, superName);
			text(writer, "name", name);
			text(writer, "version", version);
		});
	}

	private static void text(ClassWriter writer, String name, String text) {
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, name, "()Ljava/lang/String;", null, null);
		method.visitCode();
		method.visitLdcInsn(text);
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
	}

	@Test
	void aLanguageThatSeveralModsBundleIsFromOneThatLoads() throws Exception {
		add("aoff", bundling(TranslationFixture.mod("aoff", ""), "lib", "1", "[1,)", language()));
		add("bon", bundling(TranslationFixture.mod("bon", ""), "lib", "1", "[1,)", language()));
		Settling.Outcome outcome = settle("aoff");
		assertEquals(1, outcome.libraries().size());
		Discovery.Origin origin = discovery.origin(outcome.libraries().get(0).path(), outcome.resolution().loaded());
		assertEquals(new Discovery.Origin("bon.jar", "bon.jar > inner.jar"), origin);
	}

	@Test
	void whatNoModBringsSaysWhichJarInTheModsFolderItIsFrom() throws Exception {
		add("kotlin", language());
		add("carrier", listing(container(), List.of(entry("lib", "1", "[1,)", "lang.jar"), entry("stdlib", "1", "[1,)", "stdlib.jar")))
				.bytes("lang.jar", languages("1", "scala").toBytes()).bytes("stdlib.jar", stdlib("1").toBytes()));
		add("holder", listing(container(), List.of(entry("other", "1", "[1,)", "deeper.jar"))).bytes("deeper.jar",
				bundling(container(), "lib", "2", "[1,)", languages("2", "groovy")).toBytes()));
		Settling.Outcome outcome = settle();
		List<String> origins = outcome.libraries().stream().map(library -> discovery.origin(library.path(), outcome.resolution().loaded()))
				.map(origin -> origin.jar() + ": " + origin.source()).sorted().toList();
		assertEquals(List.of("carrier.jar: carrier.jar", "carrier.jar: carrier.jar > stdlib.jar", "holder.jar: holder.jar",
				"holder.jar: holder.jar > deeper.jar", "holder.jar: holder.jar > deeper.jar > inner.jar", "kotlin.jar: kotlin.jar"), origins);
	}

	@Test
	void aModIsToldWhichLanguageIsMissingOrTooOld() throws Exception {
		add("kotlin", language());
		add("served", TranslationFixture.mod("served", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""));
		add("newer", TranslationFixture.mod("newer", "modLoader = \"kotlin\"\nloaderVersion = \"[3,)\""));
		add("other", TranslationFixture.mod("other", "modLoader = \"scala\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("served"), loaded(outcome));
		assertEquals("newer needs the language loader kotlin 3 or later, but 2 is there", disabled(outcome).get("newer"));
		assertEquals("other needs the language loader scala, which is not available", disabled(outcome).get("other"));
		assertEquals(List.of(discovery.languages(outcome.resolution().loaded()).get(0).jar()), outcome.libraries().stream().map(Discovery.Library::path).toList());
	}

	/** A jar that bundles one version of the library {@code artifact}, asking for it in {@code range}. */
	private static TestJars bundling(TestJars jar, String artifact, String version, String range, TestJars inner) throws IOException {
		return jar.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + entry(artifact, version, range, "inner.jar") + "]}")
				.bytes("inner.jar", inner.toBytes());
	}

	private static String entry(String artifact, String version, String range, String path) {
		return "{\"identifier\": {\"group\": \"lib\", \"artifact\": \"" + artifact + "\"}, \"version\": {\"range\": \"" + range
				+ "\", \"artifactVersion\": \"" + version + "\"}, \"path\": \"" + path + "\"}";
	}

	private static TestJars listing(TestJars jar, List<String> entries) {
		return jar.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}");
	}

	private static TestJars container() {
		return TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nFMLModType: LIBRARY\r\n\r\n");
	}

	private static TestJars stdlib(String version) {
		return TestJars.create().text("is/stdlib", version);
	}

	/** A mod that will be left out: its class extends one that isn't there. */
	private static TestJars broken(String id) {
		return extending(id, "gone/Base");
	}

	private List<String> warnings(Settling.Outcome outcome) {
		return discovery.warnings(outcome.resolution().loaded());
	}

	@Test
	void aModThatIsNotLoadedHasNoSayInTheVersionOfALibrary() throws Exception {
		TestJars language = bundling(language(), "stdlib", "2.4", "[2.4,)", stdlib("2.4"));
		add("kotlin", language);
		add("off_a", bundling(TranslationFixture.mod("off_a", ""), "stdlib", "2.4", "[2.4,2.5)", stdlib("2.4")));
		add("off_b", bundling(TranslationFixture.mod("off_b", ""), "stdlib", "2.4", "[2.4,2.4.99]", stdlib("2.4")));
		add("wanted", bundling(TranslationFixture.mod("wanted", ""), "stdlib", "2.5", "[2.5,)", stdlib("2.5")));
		Settling.Outcome outcome = settle("off_a", "off_b");
		assertEquals(List.of("wanted"), loaded(outcome));
		assertEquals(List.of(), warnings(outcome));
	}

	@Test
	void aModThatIsTurnedOffHasNoSayInTheVersionOfALanguage() throws Exception {
		add("kff", bundling(container(), "kfflang", "6", "[6,)", language("6")));
		add("off_a", bundling(TranslationFixture.mod("off_a", ""), "kfflang", "5", "[5,6)", language("5")));
		add("off_b", bundling(TranslationFixture.mod("off_b", ""), "kfflang", "5", "[5,5.99]", language("5")));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[6,)\""));
		Settling.Outcome outcome = settle("off_a", "off_b");
		assertEquals(List.of("user"), loaded(outcome));
		assertEquals(List.of(), warnings(outcome));
	}

	/** Whether a mod loads is only known once it is translated, so the language is chosen with the mods. */
	@Test
	void aModThatIsLeftOutHasNoSayInTheVersionOfALanguage() throws Exception {
		add("kotlin", language("2"));
		add("broken", bundling(broken("broken"), "language", "3", "[3,)", language("3")));
		add("older", TranslationFixture.mod("older", "modLoader = \"kotlin\"\nloaderVersion = \"[2,3)\""));
		add("newer", TranslationFixture.mod("newer", "modLoader = \"kotlin\"\nloaderVersion = \"[3,)\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("older"), loaded(outcome));
		assertEquals("newer needs the language loader kotlin 3 or later, but 2 is there", disabled(outcome).get("newer"));
		assertEquals(List.of(), warnings(outcome));
	}

	@Test
	void aModThatLoadsBringsItsLanguageForItselfAndOthers() throws Exception {
		add("bundles", bundling(TranslationFixture.mod("bundles", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""), "language", "2", "[2,)", language()));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("bundles", "user"), loaded(outcome).stream().sorted().toList());
	}

	/** The newer copy is dropped, so the older one and the language it brings are what is there, in whatever order. */
	@Test
	void theLanguageOfTheCopyThatIsUsedCounts() throws Exception {
		TestJars older = bundling(TranslationFixture.mod("lib", ""), "language", "2", "[2,)", language("2"));
		TestJars newer = bundling(TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Main", "gone/Base", "Lapi/Mod;", writer -> { }))
				.text(TestPlatform.METADATA, TestPlatform.toml("lib", "").replace("version = \"1.0\"", "version = \"2.0\"")), "language", "3", "[3,)",
				language("3"));
		for (List<String> order : List.of(List.of("older", "newer"), List.of("newer", "older"))) {
			discovery = new Discovery(TestPlatform.PLATFORM, cache);
			for (String name : order) add(name, name.equals("older") ? older : newer);
			add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[2,3)\""));
			Settling.Outcome outcome = settle();
			assertEquals(List.of("lib", "user"), loaded(outcome).stream().sorted().toList(), order.toString());
			assertEquals(List.of("2"), discovery.languages(outcome.resolution().loaded()).stream().map(Discovery.Language::version).toList());
		}
	}

	/** Of two copies of one library one is used, chosen as of any other, whether or not it brings a language. */
	@Test
	void ofTwoCopiesOfALibraryOneIsUsedWhetherItBringsALanguageOrNot() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,)", language("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", ""), "k", "2", "[2,)", stdlib("2")));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("mod_a", "mod_b"), loaded(outcome).stream().sorted().toList());
		assertEquals("user needs the language loader kotlin, which is not available: a.jar > inner.jar brings it, "
				+ "but another copy of its library is used", disabled(outcome).get("user"));
		assertEquals(List.of("2"), versions(outcome));
	}

	@Test
	void aCopyWithALanguageIsUsedInPlaceOfAnOlderOneWithout() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,)", stdlib("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", "modLoader = \"kotlin\""), "k", "2", "[2,)", language("2")));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("mod_a", "mod_b"), loaded(outcome).stream().sorted().toList());
		assertEquals(1, outcome.libraries().size());
		assertEquals(discovery.languages(outcome.resolution().loaded()).get(0).jar(), outcome.libraries().get(0).path());
	}

	@Test
	void whatAsksForAnOlderCopyWithALanguageIsOutLikeAnyOther() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,2)", language("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", ""), "k", "2", "[2,)", stdlib("2")));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("mod_b"), loaded(outcome));
		assertTrue(disabled(outcome).get("mod_a").startsWith("a.jar > inner.jar asks for lib:k 1 or later, before 2"),
				disabled(outcome).get("mod_a"));
		assertEquals(List.of(), warnings(outcome));
	}

	/** A newer copy without a language keeps the older one's away only while its mod loads. */
	@Test
	void aLeftOutModsCopyKeepsNoLanguageAway() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,)", language("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", "[[dependencies.mod_b]]\nmodId = \"gone\"\n"), "k", "2", "[2,)", stdlib("2")));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		assertEquals(List.of("mod_a", "user"), loaded(settle()).stream().sorted().toList());
	}

	/** Which version of the test's library each of the jars for the class path is. */
	private static List<String> versions(Settling.Outcome outcome) throws IOException {
		List<String> versions = new ArrayList<>();
		for (Discovery.Library library : outcome.libraries()) {
			try (ZipFile zip = new ZipFile(library.path().toFile())) {
				ZipEntry entry = zip.getEntry("is/stdlib");
				versions.add(entry == null ? "a language" : new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		return versions;
	}

	@Test
	void aWarningIsOnlyAboutWhatIsUsed() throws Exception {
		add("kotlin", bundling(language(), "stdlib", "2.4", "[2.4,2.5)", stdlib("2.4")));
		add("gone", bundling(broken("gone"), "stdlib", "2.5", "[2.5,)", stdlib("2.5")));
		add("fine", TranslationFixture.mod("fine", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("fine"), loaded(outcome));
		assertEquals(List.of(), warnings(outcome));
	}

	/** Its supertype isn't there, which only the classes it would run with can tell. */
	@Test
	void aLanguageWhoseClassCantBeLoadedTakesOnlyItsOwnModsWithIt() throws Exception {
		add("odd", languageExtending("gone/Base", "2"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""));
		add("fine", TranslationFixture.mod("fine", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("fine"), loaded(outcome));
		String problem = "lang.Loader can't be loaded: lang/Loader: NoClassDefFoundError: there is no superclass or superinterface gone/Base";
		assertEquals("user needs the language loader kotlin, which is not available: odd.jar brings it, but it can't be used: " + problem,
				disabled(outcome).get("user"));
		assertEquals(List.of("The mod language kotlin 2 from odd.jar can't be used: " + problem), warnings(outcome));
		assertEquals(List.of(), outcome.libraries());
	}

	@Test
	void aClassThatDoesNotImplementTheServiceIsNoLanguage() throws Exception {
		add("odd", languageExtending("api/Unrelated", "2"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""));
		assertTrue(disabled(settle()).get("user").endsWith("it can't be used: lang.Loader is none"));
	}

	/** A broken copy has no say: the older one is what is there. */
	@Test
	void aBrokenLanguageDoesNotReplaceAGoodOne() throws Exception {
		add("good", language("1"));
		add("newer", languageExtending("gone/Base", "3"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[1,)\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("user"), loaded(outcome));
		assertEquals(List.of("1"), discovery.languages(outcome.resolution().loaded()).stream().map(Discovery.Language::version).toList());
	}

	/** Whatever a language's classes make the check do, only its languages are lost. */
	@Test
	void checkingALanguageIsFenced() throws Exception {
		add("large", language("2"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\"\nloaderVersion = \"[2,)\""));
		discovery.checkLanguages(jars -> {
			throw new OutOfMemoryError();
		}, false, "build 1");
		assertEquals(Map.of("kotlin", "large.jar brings it, but it can't be used: checking it takes too much memory"),
				discovery.loaders(discovery.mods().stream().map(ModJar::candidate).toList()).missing());
		assertEquals(List.of(), discovery.languages(List.of()));
	}

	/** However many languages a jar in the mods folder brings, it has one time limit, and one that ran out leaves nothing behind. */
	@Test
	void theLanguagesOfAJarShareItsTimeLimit() throws Exception {
		discovery = new Discovery(TestPlatform.PLATFORM, cache, new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20));
		TestJars slow = container();
		List<String> entries = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			entries.add(entry("l" + i, "1", "[1,)", "l" + i + ".jar"));
			slow.bytes("l" + i + ".jar", language().text("is/" + i, "").toBytes());
		}
		add("slow", slow.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		add("quick", language("1"));
		try (JarPool pool = new JarPool()) {
			discovery.checkLanguages(jars -> {
				work(Duration.ofMillis(400));
				return new World(fixture.game::get, languageApi()::get, new OpenJars(jars, pool), fixture.tweaks, Map.of(), fixture::fabricHas,
						fixture.packages::contains);
			}, false, "build 1");
		}
		assertEquals(List.of("1"), discovery.languages(List.of()).stream().map(Discovery.Language::version).toList());
		assertEquals(IntStream.range(0, 4).mapToObj(i -> "The mod language kotlin 2 from slow.jar > l" + i
				+ ".jar can't be used: checking it takes too long").toList(), discovery.warnings(List.of()));
		try (Stream<Path> kept = Files.list(folder.resolve("game/.fabricated-fml/cache/v1/entries"))) {
			assertEquals(1, kept.filter(entry -> entry.getFileName().toString().startsWith("language-")).count(), "the quick one's alone");
		}
	}

	/** Takes this much processor time, or until the {@link Fence} stops it. */
	private static void work(Duration time) {
		ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		long end = threads.getCurrentThreadCpuTime() + time.toNanos();
		while (threads.getCurrentThreadCpuTime() < end) Fence.check();
	}

	/** Whether that mod loads isn't known yet, and a language that then isn't there would have taken the place of one that is. */
	@Test
	void aLanguageCantCountOnWhatOnlyAnotherModBundles() throws Exception {
		TestJars base = TestJars.create().bytes("lib/Base.class", TranslationFixture.withInterfaces(
				TranslationFixture.type("lib/Base", null, writer -> constructor(writer, "java/lang/Object")), "api/Language"));
		add("other", bundling(TranslationFixture.mod("other", ""), "base", "1", "[1,)", base));
		add("slim", languageExtending("lib/Base", "3"));
		add("good", language("2"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		Settling.Outcome outcome = settle("other");
		assertEquals(List.of("user"), loaded(outcome));
		assertEquals(List.of("2"), discovery.languages(outcome.resolution().loaded()).stream().map(Discovery.Language::version).toList());
	}

	/** Neither on the classes of a mod's own jar: that mod may be turned off or lack something. */
	@Test
	void aLanguageCantCountOnWhatAModsJarHolds() throws Exception {
		byte[] base = TranslationFixture.withInterfaces(TranslationFixture.type("lib/Base", null, writer -> constructor(writer, "java/lang/Object")), "api/Language");
		add("other", TranslationFixture.mod("other", "[[dependencies.other]]\nmodId = \"gone\"\n", base));
		add("slim", languageExtending("lib/Base", "3"));
		add("good", language("2"));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("user"), loaded(outcome));
		assertEquals(List.of("2"), discovery.languages(outcome.resolution().loaded()).stream().map(Discovery.Language::version).toList());
	}

	private static byte[] thing() {
		return TranslationFixture.type("shared/Thing", null, writer -> constructor(writer, "java/lang/Object"));
	}

	/** The copy that is used is a library like any other, though the language in it isn't. */
	@Test
	void aCopyWhoseLanguageIsReplacedIsStillThere() throws Exception {
		add("kotlin", language("3"));
		add("a", bundling(extending("mod_a", "shared/Thing"), "k", "1", "[1,)", TestJars.create().bytes("shared/Thing.class", thing())));
		add("b", bundling(TranslationFixture.mod("mod_b", ""), "k", "2", "[2,)", language("2", thing())));
		Settling.Outcome outcome = settle();
		assertEquals(Map.of(), disabled(outcome));
		assertEquals(2, outcome.libraries().size());
		assertEquals(discovery.languages(outcome.resolution().loaded()).get(0).jar(), outcome.libraries().get(0).path(), "its classes go first");
	}

	@Test
	void aCopyWhoseLanguageCantBeUsedGivesWayToOneWithout() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,)", stdlib("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", ""), "k", "2", "[1,)", languageExtending("gone/Base", "2")));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("mod_a", "mod_b"), loaded(outcome).stream().sorted().toList());
		assertEquals(List.of("1"), versions(outcome));
	}

	/** Its wish made the older copy the one to use, which brings the language. */
	@Test
	void aLeftOutModsCopyKeepsNoLanguageThere() throws Exception {
		add("a", bundling(TranslationFixture.mod("mod_a", ""), "k", "1", "[1,)", language("1")));
		add("b", bundling(TranslationFixture.mod("mod_b", ""), "k", "2", "[1,)", stdlib("2")));
		add("c", bundling(TranslationFixture.mod("mod_c", "[[dependencies.mod_c]]\nmodId = \"gone\"\n"), "k", "1", "[1,2)", stdlib("1")));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("mod_a", "mod_b"), loaded(outcome).stream().sorted().toList());
		assertEquals(List.of("2"), versions(outcome));
		assertTrue(disabled(outcome).get("user").endsWith("but another copy of its library is used"), disabled(outcome).get("user"));
	}

	/** Of each mod that is left out it is asked which languages there would be with it, and so which copies would be used. */
	@Test
	void choosingAmongManyCopiesIsDoneOnce() throws Exception {
		String lengthy = "1" + ".1".repeat(120) + ".";
		TestJars crafted = container();
		List<String> entries = new ArrayList<>();
		for (int library = 0; library < 20; library++) {
			for (int copy = 0; copy < 16; copy++) {
				String path = library + "-" + copy + ".jar";
				entries.add(entry("k" + library, lengthy + copy, "[" + lengthy + copy + ",)", path));
				crafted.bytes(path, (copy == 0 ? language("1") : stdlib("1")).toBytes());
			}
		}
		for (int i = 0; i < 340; i++) {
			TestJars mod = TranslationFixture.mod("m" + i, "[[dependencies.m" + i + "]]\nmodId = \"gone\"\n");
			entries.add(entry("m" + i, "1", "[1,)", "m" + i + ".jar"));
			crafted.bytes("m" + i + ".jar", bundling(mod, "k" + i % 20, lengthy + i % 16, "[1,)", stdlib("1")).toBytes());
		}
		add("crafted", crafted.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		add("fine", TranslationFixture.mod("fine", ""));
		assertEquals(List.of("fine"), loaded(assertTimeoutPreemptively(Duration.ofSeconds(5), () -> settle())));
	}

	/** The reasons why copies don't fit are long, and there are as many as copies for each mod that is left out. */
	@Test
	void whyCopiesDontFitIsNotKeptForEachMod() throws Exception {
		String name = "\u0144".repeat(500);
		List<String> entries = new ArrayList<>(List.of(entry("k", "1", "[1,1]", "lang.jar")));
		for (int copy = 0; copy < 500; copy++) entries.add(entry("k", "1", "[1,1]", name + ".jar"));
		TestJars deep = listing(container().bytes("lang.jar", language("1").toBytes()).bytes(name + ".jar", stdlib("1").toBytes()), entries);
		for (int depth = 0; depth < 6; depth++) {
			deep = listing(container().bytes(name + ".jar", deep.toBytes()), List.of(entry("c" + depth, "1", "[1,)", name + ".jar")));
		}
		TestJars crafted = container().bytes("deep.jar", deep.toBytes());
		entries = new ArrayList<>(List.of(entry("c", "1", "[1,)", "deep.jar")));
		for (int i = 0; i < 250; i++) {
			TestJars mod = TranslationFixture.mod("m" + i, "[[dependencies.m" + i + "]]\nmodId = \"gone\"\n");
			entries.add(entry("m" + i, "1", "[1,)", "m" + i + ".jar"));
			crafted.bytes("m" + i + ".jar", bundling(mod, "k", "2", "[2,2]", stdlib("2")).toBytes());
		}
		add("crafted", listing(crafted, entries));
		add("fine", TranslationFixture.mod("fine", ""));
		assertEquals(List.of("fine"), loaded(settle()));
	}

	/** Each brings a copy of its own, so that others are there with each. */
	@Test
	void manyLeftOutModsWithCopiesOfTheirOwnAreSoonDealtWith() throws Exception {
		for (int jar = 0; jar < 3; jar++) {
			String lengthy = "1." + jar + ".1".repeat(110) + ".";
			TestJars crafted = container().bytes("lang.jar", language("1").toBytes()).bytes("other.jar", stdlib("1").toBytes());
			List<String> entries = new ArrayList<>();
			for (int copy = 0; copy < 16; copy++) entries.add(entry("k", lengthy + copy, "[" + lengthy + copy + ",)", copy == 0 ? "lang.jar" : "other.jar"));
			for (int i = 0; i < 500; i++) {
				String id = "m" + jar + "x" + i;
				String version = lengthy + i % 16;
				entries.add(entry(id, "1", "[1,)", id + ".jar"));
				crafted.bytes(id + ".jar", bundling(TranslationFixture.mod(id, "[[dependencies." + id + "]]\nmodId = \"gone\"\n"),
						"k", version, "[" + version + ",)", stdlib("1")).toBytes());
			}
			add("crafted" + jar, listing(crafted, entries));
		}
		add("fine", TranslationFixture.mod("fine", ""));
		assertEquals(List.of("fine"), loaded(assertTimeoutPreemptively(Duration.ofSeconds(8), () -> settle())));
	}

	/** Jars of which each has the newest of one language and an older of another are given up one after the other. */
	@Test
	void languagesThatAreGivenUpOneByOneAreSoonDealtWith() throws Exception {
		String lengthy = "1" + ".1".repeat(50) + ".";
		int number = 1000;
		for (int jar = 0; jar < 2; jar++) {
			TestJars crafted = container();
			List<String> entries = new ArrayList<>();
			if (jar == 0) {
				entries.add(entry("top", "1", "[1,)", "top.jar"));
				crafted.bytes("top.jar", languages("9", "first").toBytes());
			}
			for (int i = 0; i < 31; i++) {
				entries.add(entry("l" + number, "1", "[1,)", i + ".jar"));
				crafted.bytes(i + ".jar", languages(lengthy + number++, "first", "second").toBytes());
			}
			for (int i = 0; i < 900; i++) {
				String id = "m" + jar + "x" + i;
				entries.add(entry(id, "1", "[1,)", id + ".jar"));
				crafted.bytes(id + ".jar", TranslationFixture.mod(id, "[[dependencies." + id + "]]\nmodId = \"gone\"\n").toBytes());
			}
			add("crafted" + jar, listing(crafted, entries));
		}
		add("fine", TranslationFixture.mod("fine", ""));
		assertEquals(List.of("fine"), loaded(assertTimeoutPreemptively(Duration.ofSeconds(8), () -> settle())));
	}

	/** The language goes with the mod that brings it, so what is written in it goes too. */
	@Test
	void aLeftOutModsLanguageIsThereForNoOtherMod() throws Exception {
		add("brings", bundling(TranslationFixture.mod("brings", "[[dependencies.brings]]\nmodId = \"gone\"\n"), "k", "1", "[1,)", language("2")));
		add("user", TranslationFixture.mod("user", "modLoader = \"kotlin\""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of(), loaded(outcome));
		assertTrue(disabled(outcome).get("user").startsWith("user needs the language loader kotlin, which is not available"),
				disabled(outcome).get("user"));
	}

	/** Its own language would be there if it loaded, so what keeps it out is something else. */
	@Test
	void aLeftOutModIsToldWhatItLacksWithItsOwnLanguageThere() throws Exception {
		add("own", bundling(TranslationFixture.mod("own", "modLoader = \"kotlin\"\n[[dependencies.own]]\nmodId = \"gone\"\n"),
				"k", "1", "[1,)", language("2")));
		String reason = disabled(settle()).get("own");
		assertTrue(reason.contains("gone") && !reason.contains("language loader"), reason);
	}

	/** A dedicated server doesn't have the game's classes for the client, and runs none of the code for them. */
	@Test
	void aLanguageMayNameWhatOnlyTheClientHas() throws Exception {
		byte[] loader = TranslationFixture.type("lang/Loader", "api/Base", null, writer -> {
			MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
			constructor.visitCode();
			constructor.visitVarInsn(Opcodes.ALOAD, 0);
			constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "api/Base", "<init>", "()V", false);
			constructor.visitMethodInsn(Opcodes.INVOKESTATIC, "game/client/Screen", "open", "()V", false);
			constructor.visitInsn(Opcodes.RETURN);
			constructor.visitMaxs(1, 1);
			MethodVisitor name = writer.visitMethod(Opcodes.ACC_PUBLIC, "name", "()Ljava/lang/String;", null, null);
			name.visitCode();
			name.visitLdcInsn("kotlin");
			name.visitInsn(Opcodes.ARETURN);
			name.visitMaxs(1, 1);
		});
		add("client", language().bytes("lang/Loader.class", loader));
		for (boolean client : List.of(false, true)) {
			try (JarPool pool = new JarPool()) {
				discovery.checkLanguages(jars -> new World(fixture.game::get, languageApi()::get, new OpenJars(jars, pool), fixture.tweaks, Map.of(),
						fixture::fabricHas, fixture.packages::contains), client, "build 1");
			}
			assertEquals(client ? 0 : 1, discovery.languages(List.of()).size());
		}
	}

	/** A language's jar has no mod it belongs to; a mod with other copies of its classes must still be told about them. */
	@Test
	void aLanguageJarBelongsToNoMod() throws Exception {
		add("kotlin", language(TranslationFixture.type("dup/Shared", "api/Base", null, writer -> { })));
		add("user", TranslationFixture.mod("user", "", TranslationFixture.type("user/Main", "gone/Type", "Lapi/Mod;", writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("copy", "1", "copy.jar"))
				.bytes("copy.jar", TestJars.create().bytes("dup/Shared.class", TranslationFixture.type("dup/Shared", null, writer -> { })).toBytes()));
		add("fine", TranslationFixture.mod("fine", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("fine"), loaded(outcome));
		assertTrue(disabled(outcome).get("user").contains("gone"), disabled(outcome).toString());
	}
}
