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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class SettlingTest {
	private static final String CONFIG = "[[mixins]]\nconfig = \"shared.json\"";
	private static final String EMPTY = "{\"package\": \"some.mixin\", \"mixins\": []}";

	private final TranslationFixture fixture = new TranslationFixture();
	@TempDir
	Path folder;
	private TranslationCache cache;
	private Discovery discovery;
	/** How often all mods were checked, and how often only the ones that were tried beside the others. */
	private int rounds;
	private int tries;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
	}

	private void add(String name, TestJars jar) throws IOException {
		discovery.add(Files.write(folder.resolve(name + ".jar"), jar.toBytes()));
		assertEquals(List.of(), discovery.refused());
	}

	private Settling.Outcome settle(String... off) throws Exception {
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), TestPlatform.PLATFORM.loaders());
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false));
		try (JarPool pool = new JarPool()) {
			discovery.checkLanguages(jars -> {
				OpenJars open = new OpenJars(jars, pool);
				return new World(fixture.game::get, languageApi()::get, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
			}, false, "build 1");
			return new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of()).settle(List.of(off), (mods, checked, libraries, ids) -> {
				if (checked.size() == mods.size()) rounds++;
				else tries++;
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
	}

	/** The interface that makes a class a mod language, and a class of the platform that has it. */
	private static Map<String, byte[]> languageApi() {
		ClassWriter service = new ClassWriter(0);
		service.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "api/Language", null, "java/lang/Object", null);
		service.visitEnd();
		byte[] base = TranslationFixture.withInterfaces(TranslationFixture.type("api/Base", null, writer -> constructor(writer, "java/lang/Object")),
				"api/Language");
		return Map.of("api/Language", service.toByteArray(), "api/Base", base, "api/Unrelated",
				TranslationFixture.type("api/Unrelated", null, writer -> constructor(writer, "java/lang/Object")));
	}

	private static void constructor(ClassWriter writer, String superName) {
		MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		constructor.visitCode();
		constructor.visitVarInsn(Opcodes.ALOAD, 0);
		constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
		constructor.visitInsn(Opcodes.RETURN);
		constructor.visitMaxs(1, 1);
		constructor.visitEnd();
	}

	@Test
	void whoNeedsAModOfAJarThatCantBeUsedIsToldWhy() throws Exception {
		discovery.add(Files.write(folder.resolve("lib.jar"), TranslationFixture.mod("lib", "")
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("inner", "1", "inner.jar")).toBytes()));
		assertEquals(1, discovery.refused().size());
		discovery.add(Files.write(folder.resolve("user.jar"), TranslationFixture.mod("user", "[[dependencies.user]]\nmodId = \"lib\"\n").toBytes()));
		String reason = disabled(settle()).get("user");
		assertTrue(reason.startsWith("user needs lib, which is disabled: ") && reason.endsWith(discovery.refused().get(0).reason()), reason);
	}

	private static List<String> loaded(Settling.Outcome outcome) {
		return outcome.resolution().loaded().stream().map(one -> one.file().first().id()).toList();
	}

	private static Map<String, String> disabled(Settling.Outcome outcome) {
		return outcome.resolution().disabled().stream().collect(Collectors.toMap(one -> one.candidate().file().first().id(), one -> one.reason()));
	}

	/** A mod of one class that extends another mod's, without saying that it needs that mod. */
	private static TestJars extending(String id, String superName) {
		return TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", superName, "Lapi/Mod;", writer -> { }));
	}

	/** A library with the language {@code kotlin} 2, and {@code classes}. */
	private static TestJars language(byte[]... classes) {
		return language("2", classes);
	}

	private static TestJars language(String version, byte[]... classes) {
		return languageExtending("api/Base", version, classes);
	}

	private static TestJars languageExtending(String superName, String version, byte[]... classes) {
		String loader = "lang/Loader";
		TestJars jar = TestJars.create()
				.text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nFMLModType: LIBRARY\r\nImplementation-Version: " + version + "\r\n\r\n")
				.text("META-INF/services/api.Language", "lang.Loader")
				.bytes(loader + ".class", TranslationFixture.type(loader, superName, null, writer -> {
					constructor(writer, superName);
					MethodVisitor name = writer.visitMethod(Opcodes.ACC_PUBLIC, "name", "()Ljava/lang/String;", null, null);
					name.visitCode();
					name.visitLdcInsn("kotlin");
					name.visitInsn(Opcodes.ARETURN);
					name.visitMaxs(0, 0);
					MethodVisitor own = writer.visitMethod(Opcodes.ACC_PUBLIC, "version", "()Ljava/lang/String;", null, null);
					own.visitCode();
					own.visitLdcInsn(version);
					own.visitInsn(Opcodes.ARETURN);
					own.visitMaxs(0, 0);
				}));
		for (byte[] one : classes) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		return jar;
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
				discovery.missing(discovery.mods().stream().map(ModJar::candidate).toList()));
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

	@Test
	void whatNeedsABrokenModGoesWithIt() throws Exception {
		add("bad", extending("bad", "gone/Type"));
		add("user", extending("user", "bad/Main"));
		add("fine", TranslationFixture.mod("fine", ""));
		add("off", TranslationFixture.mod("off", ""));
		Settling.Outcome outcome = settle("off");
		assertEquals(List.of("fine"), loaded(outcome));
		assertEquals(List.of("fine"), outcome.mods().stream().map(one -> one.mod().file().first().id()).toList());
		assertEquals(Set.of("bad", "user", "off"), disabled(outcome).keySet());
	}

	@Test
	void ofTwoModsWithTheSameConfigNameTheFirstKeepsIt() throws Exception {
		add("aaa", TranslationFixture.mod("aaa", CONFIG).text("shared.json", EMPTY));
		add("bbb", TranslationFixture.mod("bbb", CONFIG).text("shared.json", EMPTY));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa"), loaded(outcome));
		assertTrue(disabled(outcome).get("bbb").contains("same name as one of aaa"), disabled(outcome).toString());
	}

	/** Naming another mod's config would otherwise be enough to turn it off. */
	@Test
	void aBrokenModKeepsNoConfigNameFromAnother() throws Exception {
		add("aaa", TranslationFixture.mod("aaa", CONFIG));
		add("abb", TranslationFixture.mod("abb", CONFIG, TranslationFixture.type("abb/Main", "gone/Type", "Lapi/Mod;", writer -> { })).text("shared.json", EMPTY));
		add("real", TranslationFixture.mod("real", CONFIG).text("shared.json", EMPTY));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("real"), loaded(outcome));
		assertEquals(Set.of("aaa", "abb"), disabled(outcome).keySet());
	}

	/** Each round finds one more of them broken, and one jar may bundle a thousand. */
	@Test
	void modsThatBreakOneAfterAnotherEndWithTheirJar() throws Exception {
		addChain();
		add("fine", TranslationFixture.mod("fine", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("fine"), loaded(outcome));
		assertEquals(61, outcome.resolution().disabled().size());
		assertTrue(rounds <= Settling.PATIENCE + 2, rounds + " rounds");
		assertTrue(disabled(outcome).get("chain").contains("its jar also holds m"), disabled(outcome).get("chain"));
	}

	/** What one jar uses up of the patience is not taken from another. */
	@Test
	void aModBesideSuchAJarLosesOnlyWhatIsBroken() throws Exception {
		addChain();
		add("aaa", TranslationFixture.mod("aaa", CONFIG).text("shared.json", EMPTY));
		add("honest", TranslationFixture.mod("honest", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("addon", "1", "addon.jar"))
				.bytes("addon.jar", TranslationFixture.mod("honest_addon", CONFIG).text("shared.json", EMPTY).toBytes()));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa", "honest"), loaded(outcome));
		assertTrue(disabled(outcome).get("honest_addon").contains("same name as one of aaa"), disabled(outcome).get("honest_addon"));
	}

	/** A mod that calls a method of a class of its own. */
	private static TestJars calling(String id, String toml) {
		return TranslationFixture.mod(id, toml, TranslationFixture.type(id + "/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", id + "/Lib", "hello()V")), TranslationFixture.type(id + "/Lib", null,
				writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")));
	}

	/** Loads first, and brings a class of good's without the method that good calls. */
	private static TestJars copying(String toml, String superName) {
		return TranslationFixture.mod("aaa", toml, TranslationFixture.type("aaa/Main", superName, "Lapi/Mod;", writer -> { }),
				TranslationFixture.type("good/Lib", null, writer -> { }));
	}

	private static String dependency(String owner, String id, String more) {
		return "[[dependencies." + owner + "]]\nmodId = \"" + id + "\"\n" + more + "\n";
	}

	/** At runtime there is one class of each name, and the first mod's is it. */
	@Test
	void aModThatBreaksWithAnothersCopyOfItsClassSaysWhose() throws Exception {
		add("good", calling("good", ""));
		add("evil", copying("", "java/lang/Object"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa"), loaded(outcome));
		assertTrue(disabled(outcome).get("good").startsWith("other copies of some of its classes are used, from evil.jar: "), disabled(outcome).get("good"));
		assertTrue(disabled(outcome).get("good").contains("good/Lib.hello"), disabled(outcome).get("good"));
	}

	@Test
	void theSameClassInTwoModsIsNobodysFault() throws Exception {
		TestJars good = calling("good", "");
		add("good", good);
		add("same", TranslationFixture.mod("aaa", "", TranslationFixture.type("good/Lib", null,
				writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa", "good"), loaded(outcome));
		assertTrue(outcome.mods().stream().allMatch(mod -> mod.copied().isEmpty()));
	}

	/** Whatever the copying mod fails for, it isn't there, and neither is its copy. */
	@Test
	void aModThatIsNotThereTakesNoneWithIt() throws Exception {
		add("good", calling("good", ""));
		add("evil", copying("", "gone/Type"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("good"), loaded(outcome));
		assertEquals(Set.of("aaa"), disabled(outcome).keySet());
	}

	@Test
	void aModThatBreaksTheOneItNeedsGoesInstead() throws Exception {
		add("good", calling("good", ""));
		add("evil", copying(dependency("aaa", "good", "ordering = \"BEFORE\""), "java/lang/Object"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("good"), loaded(outcome));
		assertTrue(disabled(outcome).get("aaa").contains("beside it good can't be loaded"), disabled(outcome).get("aaa"));
	}

	/** Each has a copy of the other's class, but only one of them works without the other. */
	@Test
	void ofTwoModsThatBreakEachOtherTheOneThatIsBrokenAnywayGoes() throws Exception {
		// Good's own class is in a library, and those come after all mods.
		TestJars good = TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "good/Lib", "hello()V")), TranslationFixture.type("zzz/Lib", null, writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("lib", "1", "lib.jar"))
				.bytes("lib.jar", TestJars.create().bytes("good/Lib.class", TranslationFixture.type("good/Lib", null,
						writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))).toBytes());
		TestJars evil = TranslationFixture.mod("zzz", "", TranslationFixture.type("zzz/Main", "gone/Type", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "zzz/Lib", "hello()V")), TranslationFixture.type("good/Lib", null, writer -> { }),
				TranslationFixture.type("zzz/Lib", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")));
		add("good", good);
		add("evil", evil);
		assertEquals(List.of("good"), loaded(settle()));
	}

	@Test
	void aLibraryOfAModThatIsNotThereDecidesNothing() throws Exception {
		add("good", TranslationFixture.mod("good", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("shared", "1.5", "lib.jar")
				.replace("[1,)", "[1.5,2)")).bytes("lib.jar", TestJars.create().text("old", "x").toBytes()));
		add("evil", extending("aaa", "gone/Type").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("shared", "3", "lib.jar")
				.replace("[1,)", "[3,)")).bytes("lib.jar", TestJars.create().text("new", "x").toBytes()));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("good"), loaded(outcome));
		assertEquals(1, outcome.libraries().size());
	}

	@Test
	void aBrokenModKeepsNoIdFromAnother() throws Exception {
		add("good", TranslationFixture.mod("good", ""));
		add("user", TranslationFixture.mod("user", dependency("user", "good", "")));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("good", "").replace("1.0", "99"))
				.bytes("evil/Main.class", TranslationFixture.type("evil/Main", "gone/Type", "Lapi/Mod;", writer -> { })));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("good", "user"), loaded(outcome));
		assertEquals("good.jar", outcome.mods().get(0).mod().candidate().source());
		assertEquals(List.of("evil.jar"), outcome.resolution().disabled().stream().map(one -> one.candidate().source()).toList());
		assertEquals(2, rounds, "one with evil and one with good in its place");
	}

	/** Nor when that turns out before anything is translated. */
	@Test
	void aModThatLacksWhatItNeedsKeepsNoIdFromAnother() throws Exception {
		add("good", TranslationFixture.mod("good", ""));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("good", dependency("good", "absent", "")).replace("1.0", "99")));
		assertEquals(List.of("good"), loaded(settle()));
		assertEquals(1, rounds);
	}

	@Test
	void aModIsOnlyOutForOneItCantBeUsedWithWhenThatOneIsThere() throws Exception {
		add("good", TranslationFixture.mod("good", dependency("good", "aaa", "type = \"incompatible\"")
				+ dependency("good", "aab", "type = \"optional\"\nversionRange = \"[5,)\"")));
		add("aaa", extending("aaa", "gone/Type"));
		add("aab", extending("aab", "gone/Type"));
		assertEquals(List.of("good"), loaded(settle()));
		add("real", TranslationFixture.mod("aaa", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa"), loaded(outcome));
		assertTrue(disabled(outcome).get("good").contains("can't be used with"), disabled(outcome).get("good"));
	}

	/** Without the one that lost its config's name the first no longer works. */
	@Test
	void aConfigNameGoesBackWhenItsHolderIsGone() throws Exception {
		add("real", TranslationFixture.mod("real", CONFIG, TranslationFixture.type("real/Base", null, writer -> { })).text("shared.json", EMPTY));
		add("evil", TranslationFixture.mod("aaa", CONFIG, TranslationFixture.type("aaa/Main", "real/Base", "Lapi/Mod;", writer -> { })).text("shared.json", EMPTY));
		assertEquals(List.of("real"), loaded(settle()));
	}

	/** One jar's mods take turns: one breaks good while the other isn't there, and that one breaks the first once good is out. */
	@Test
	void aModIsBackWhenWhatTookItOutGoesLater() throws Exception {
		add("good", calling("good", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("two", "1", "two.jar"))
				.bytes("two.jar", TranslationFixture.mod("good_two", "").toBytes()));
		TestJars second = TranslationFixture.mod("aab", "", TranslationFixture.type("aab/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "aab/Lib", "hello()V")), TranslationFixture.type("aab/Lib", null,
				writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")), TranslationFixture.type("good/Lib", null, writer -> { }));
		add("evil", TranslationFixture.mod("aaa", dependency("aaa", "good", "type = \"incompatible\""), TranslationFixture.type("aab/Lib", null, writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("second", "1", "second.jar")).bytes("second.jar", second.toBytes()));
		assertEquals(List.of("good", "good_two"), loaded(settle()));
	}

	@Test
	void ofModsThatRuleOutOneAnotherInARowAsManyLoadAsCan() throws Exception {
		add("a", TranslationFixture.mod("aaa", dependency("aaa", "aab", "type = \"incompatible\"")));
		add("b", TranslationFixture.mod("aab", dependency("aab", "aac", "type = \"incompatible\"")));
		add("c", TranslationFixture.mod("aac", dependency("aac", "aad", "type = \"incompatible\"")));
		add("d", TranslationFixture.mod("aad", ""));
		assertEquals(List.of("aaa", "aad"), loaded(settle()));
	}

	/** Without the last of them the others change places. */
	@Test
	void whatAModThatIsNotThereRuledOutLoads() throws Exception {
		add("a", TranslationFixture.mod("aaa", dependency("aaa", "aab", "type = \"incompatible\"")));
		add("b", TranslationFixture.mod("aab", dependency("aab", "aac", "type = \"incompatible\"")));
		add("c", TranslationFixture.mod("aac", dependency("aac", "aad", "type = \"incompatible\"")));
		add("d", extending("aad", "gone/Type"));
		assertEquals(List.of("aaa", "aac"), loaded(settle()));
	}

	/** There is no answer that is right for all three. */
	@Test
	void modsThatRuleOutOneAnotherAllAroundEndSomewhere() throws Exception {
		add("a", TranslationFixture.mod("aaa", dependency("aaa", "aab", "type = \"incompatible\"")));
		add("b", TranslationFixture.mod("aab", dependency("aab", "aac", "type = \"incompatible\"")));
		add("c", TranslationFixture.mod("aac", dependency("aac", "aaa", "type = \"incompatible\"")));
		add("good", TranslationFixture.mod("good", ""));
		Settling.Outcome outcome = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> settle());
		assertTrue(loaded(outcome).contains("good"));
		assertEquals(2, loaded(outcome).size(), loaded(outcome).toString());
	}

	@Test
	void ofTwoModsThatWantToLoadFirstOneDoes() throws Exception {
		add("a", TranslationFixture.mod("aaa", dependency("aaa", "aab", "type = \"optional\"\nordering = \"BEFORE\"")));
		add("b", TranslationFixture.mod("aab", dependency("aab", "aaa", "type = \"optional\"\nordering = \"BEFORE\"")));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("aaa"), loaded(outcome));
		assertTrue(disabled(outcome).get("aab").contains("in a circle"), disabled(outcome).get("aab"));
	}

	/** The second mod of a jar counts too. */
	@Test
	void aBrokenModKeepsNoSecondIdFromAnother() throws Exception {
		String second = "\n[[mods]]\nmodId = \"shared\"\n";
		add("good", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("good", "") + second));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("aaa", "") + second)
				.bytes("aaa/Main.class", TranslationFixture.type("aaa/Main", "gone/Type", "Lapi/Mod;", writer -> { })));
		assertEquals(List.of("good"), loaded(settle()));
	}

	/** Nor when its jar lacks what it needs, which shows before anything is translated. */
	@Test
	void aModThatLacksWhatItNeedsKeepsNoSecondIdFromAnother() throws Exception {
		String second = "\n[[mods]]\nmodId = \"shared\"\n";
		add("good", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("good", "") + second));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("aaa", dependency("aaa", "absent", "")) + second));
		assertEquals(List.of("good"), loaded(settle()));
	}

	/** Neither works beside the other: each has a copy of a class of the other that is taken first. */
	@Test
	void ofTwoModsThatBreakEachOtherOneLoads() throws Exception {
		add("a", mutual("aaa", "aab"));
		add("b", mutual("aab", "aaa"));
		assertEquals(1, loaded(settle()).size());
		assertTrue(rounds + tries <= 8, rounds + " rounds and " + tries + " tries");
	}

	/** Its own class is in a library, and those come after all mods. */
	private static TestJars mutual(String id, String other) throws IOException {
		return TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", id + "/Lib", "hello()V")), TranslationFixture.type(other + "/Lib", null, writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle(id, "1", "lib.jar"))
				.bytes("lib.jar", TestJars.create().bytes(id + "/Lib.class", TranslationFixture.type(id + "/Lib", null,
						writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))).toBytes());
	}

	/** One after the other they break good, and then break without it. */
	@Test
	void aModIsBackHoweverManyOfAJarTookItOut() throws Exception {
		add("good", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "good/Lib", "hello()V")), TranslationFixture.type("good/Lib", null,
				writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")), TranslationFixture.type("good/Other", null,
				writer -> TranslationFixture.uses(writer, "ping", "game/Level", "open")))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("two", "1", "two.jar"))
				.bytes("two.jar", TranslationFixture.mod("good_two", "").toBytes()));
		TestJars evil = TestJars.create();
		List<String> entries = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			StringBuilder earlier = new StringBuilder();
			for (int j = 0; j < i; j++) earlier.append(dependency("aa" + i, "aa" + j, "type = \"incompatible\""));
			evil.bytes(i + ".jar", TranslationFixture.mod("aa" + i, earlier.toString(), TranslationFixture.type("aa" + i + "/Main", "Lapi/Mod;",
					writer -> TranslationFixture.uses(writer, "<clinit>", "good/Other", "ping()V")), TranslationFixture.type("good/Lib", null, writer -> { }))
					.toBytes());
			entries.add(TranslationFixture.bundle("a" + i, "1", i + ".jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("evil", evil.text(TestPlatform.METADATA, TestPlatform.toml("aa", "")).text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		assertEquals(List.of("good", "good_two"), loaded(settle()));
	}

	@Test
	void aJarOfModsThatRuleOutOneAnotherIsNoWork() throws Exception {
		add("good", TranslationFixture.mod("good", ""));
		TestJars evil = TranslationFixture.mod("aaa", "");
		List<String> entries = new ArrayList<>();
		for (int i = 10; i < 30; i++) {
			evil.bytes(i + ".jar", TranslationFixture.mod("evil" + i, dependency("evil" + i, "evil" + (i + 1), "type = \"incompatible\"")).toBytes());
			entries.add(TranslationFixture.bundle("a" + i, "1", i + ".jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("evil", evil.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		assertEquals(List.of("aaa", "evil29", "good"), loaded(settle()));
		assertTrue(rounds + tries <= 2, rounds + " rounds and " + tries + " tries");
	}

	/** Mods often bundle the same library, so that alone is no reason to look at a broken one again. */
	@Test
	void theSameLibraryFromAnotherModIsNoExcuse() throws Exception {
		byte[] library = TestJars.create().text("library", "x").toBytes();
		for (String id : List.of("aaa", "aab")) {
			add(id, extending(id, "gone/Type").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("lib", "1", "lib.jar")).bytes("lib.jar", library));
		}
		add("good", TranslationFixture.mod("good", ""));
		assertEquals(List.of("good"), loaded(settle()));
		assertEquals(2, rounds);
	}

	/** What needs the copy that is used is only out until the other copy takes its place. */
	@Test
	void whatNeedsABrokenCopyGetsTheOther() throws Exception {
		add("lib", TranslationFixture.mod("lib", ""));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "").replace("1.0", "99"))
				.bytes("evil/Main.class", TranslationFixture.type("evil/Main", "gone/Type", "Lapi/Mod;", writer -> { })));
		add("app", TranslationFixture.mod("app", dependency("app", "lib", "")));
		add("other", TranslationFixture.mod("other", dependency("other", "app", "type = \"incompatible\"")));
		assertEquals(List.of("lib", "app"), loaded(settle()));
	}

	/** The same where it shows before anything is translated. */
	@Test
	void whatNeedsACopyThatLacksWhatItNeedsGetsTheOther() throws Exception {
		add("lib", TranslationFixture.mod("lib", ""));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", dependency("lib", "absent", "")).replace("1.0", "99")));
		add("app", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("app", dependency("app", "lib", "")).replace("1.0", "2.0")));
		add("old", TranslationFixture.mod("app", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("lib", "app"), loaded(outcome));
		assertEquals("app.jar", outcome.mods().get(1).mod().candidate().source());
	}

	@Test
	void whatCantUseABrokenCopyGetsTheOther() throws Exception {
		add("lib", TranslationFixture.mod("lib", ""));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "").replace("1.0", "99"))
				.bytes("evil/Main.class", TranslationFixture.type("evil/Main", "gone/Type", "Lapi/Mod;", writer -> { })));
		add("app", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("app", dependency("app", "lib", "versionRange = \"[1,2)\""))
				.replace("1.0", "2.0")));
		add("old", TranslationFixture.mod("app", ""));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("lib", "app"), loaded(outcome));
		assertEquals("app.jar", outcome.mods().get(1).mod().candidate().source());
	}

	/** Its config is only applied beside the other mod, and that isn't the one it was made for. */
	@Test
	void aConfigForAnotherModIsNoFaultWithoutThatMod() throws Exception {
		add("good", TranslationFixture.mod("good", "[[mixins]]\nconfig = \"good.json\"\nrequiredMods = [\"jei\"]",
				TranslationFixture.mixinAdding("good/mixin/Wrong", "gone/Type", "added"))
				.text("good.json", "{\"required\": true, \"package\": \"good.mixin\", \"mixins\": [\"Missing\"]}"));
		add("evil", extending("jei", "gone/Type"));
		assertEquals(List.of("good"), loaded(settle()));
	}

	/** What is broken here is only the copy of a mod that a newer, broken one took the place of. */
	@Test
	void aBrokenCopyOfAModIsNoFaultOfItsUser() throws Exception {
		byte[] calls = TranslationFixture.type("app/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V"));
		byte[] api = TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "").replace("1.0", "99"))
				.bytes("evil/Main.class", TranslationFixture.type("evil/Main", "gone/Type", "Lapi/Mod;", writer -> { }))
				.bytes("lib/Api.class", TranslationFixture.type("lib/Api", null, writer -> { })));
		add("lib", TranslationFixture.mod("lib", "", api));
		add("app", TranslationFixture.mod("app", dependency("app", "lib", ""), calls));
		assertEquals(List.of("lib", "app"), loaded(settle()));
	}

	@Test
	void aBrokenCopyOfABundledModIsNoFaultOfItsUser() throws Exception {
		byte[] calls = TranslationFixture.type("app/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V"));
		byte[] api = TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"));
		add("evil", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "").replace("1.0", "99"))
				.bytes("evil/Main.class", TranslationFixture.type("evil/Main", "gone/Type", "Lapi/Mod;", writer -> { }))
				.bytes("lib/Api.class", TranslationFixture.type("lib/Api", null, writer -> { })));
		add("app", TranslationFixture.mod("app", "", calls).text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("lib", "1", "lib.jar"))
				.bytes("lib.jar", TranslationFixture.mod("lib", "", api).toBytes()));
		assertEquals(Set.of("lib", "app"), Set.copyOf(loaded(settle())));
	}

	@Test
	void aBrokenModsLibraryIsNoFaultOfItsUser() throws Exception {
		TestJars real = TestJars.create().bytes("lib/Api.class", TranslationFixture.type("lib/Api", null,
				writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")));
		TestJars fake = TestJars.create().bytes("lib/Api.class", TranslationFixture.type("lib/Api", null, writer -> { }));
		add("good", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V")))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("api", "1.5", "lib.jar")).bytes("lib.jar", real.toBytes()));
		add("evil", extending("aaa", "gone/Type")
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("api", "1.9", "lib.jar")).bytes("lib.jar", fake.toBytes()));
		assertEquals(List.of("good"), loaded(settle()));
		// The same from the cache.
		assertEquals(List.of("good"), loaded(settle()));
	}

	/** A jar of a thousand mods could otherwise have all decided again a thousand times. */
	@Test
	void aJarIsOnlyLeftOutPieceByPieceOnce() throws Exception {
		add("good", calling("good", ""));
		TestJars evil = copying("", "gone/Type");
		List<String> entries = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			String id = "aab" + (char) ('a' + i / 10) + i % 10;
			evil.bytes(id + ".jar", TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", "gone/Type", "Lapi/Mod;", writer -> { }),
					TranslationFixture.type("good/Lib", null, writer -> { })).toBytes());
			entries.add(TranslationFixture.bundle(id, "1", id + ".jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("evil", evil.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("good"), loaded(outcome));
		assertTrue(rounds <= 6, rounds + " rounds");
	}

	private void addChain() throws IOException {
		TestJars chain = TranslationFixture.mod("chain", "");
		List<String> entries = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			String path = "in" + i + ".jar";
			// What each brings for the next is fine by itself, so it is missed only once its mod is gone.
			TestJars mod = extending("m" + i, i == 0 ? "gone/Type" : "m" + (i - 1) + "/Base");
			chain.bytes(path, mod.bytes("m" + i + "/Base.class", TranslationFixture.type("m" + i + "/Base", null, writer -> { })).toBytes());
			entries.add(TranslationFixture.bundle("m" + i, "1", path).replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("chain", chain.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
	}
}
