package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class ModLanguagesTest {
	private static final String SERVICE = "META-INF/services/api.Language";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";
	private static final String REFUSED = "the jar can't be used: it brings a mod language that can't be used: ";

	@TempDir
	Path folder;
	private TranslationCache cache;
	private Discovery discovery;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
	}

	/** A language class; one without a name works it out, one without a version looks up its manifest's. */
	private static byte[] type(String name, String language, String version, int access, String... interfaces) {
		return type(name, "java/lang/Object", language, version == null ? ModLanguagesTest::lookedUp : written(version), access, interfaces);
	}

	/** @param version the body of its {@code version()}, or null for none */
	private static byte[] type(String name, String superName, String language, Consumer<MethodVisitor> version, int access, String... interfaces) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V17, access, name, null, superName, interfaces);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		text(writer, "name", language == null ? ModLanguagesTest::workedOut : written(language));
		if (version != null) text(writer, "version", version);
		writer.visitEnd();
		return writer.toByteArray();
	}

	private static Consumer<MethodVisitor> written(String text) {
		return method -> method.visitLdcInsn(text);
	}

	private static void workedOut(MethodVisitor method) {
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false);
	}

	/** As the platform's own loaders do, with a version for a jar whose manifest names none. */
	private static void lookedUp(MethodVisitor method) {
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "getClass", "()Ljava/lang/Class;", false);
		method.visitMethodInsn(Opcodes.INVOKESTATIC, "api/Jar", "version", "(Ljava/lang/Class;)Ljava/util/Optional;", false);
		method.visitLdcInsn("0");
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
		method.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
	}

	/** As a Kotlin loader may do, which checks what it gets. */
	private static void askedOfThePackage(MethodVisitor method) {
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "getClass", "()Ljava/lang/Class;", false);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getPackage", "()Ljava/lang/Package;", false);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Package", "getImplementationVersion", "()Ljava/lang/String;", false);
		method.visitInsn(Opcodes.DUP);
		method.visitLdcInsn("getImplementationVersion(...)");
		method.visitMethodInsn(Opcodes.INVOKESTATIC, "some/Checks", "notNull", "(Ljava/lang/Object;Ljava/lang/String;)V", false);
	}

	private static void text(ClassWriter writer, String name, Consumer<MethodVisitor> body) {
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, name, "()Ljava/lang/String;", null, null);
		method.visitCode();
		body.accept(method);
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
	}

	private static byte[] type(String name, String language, String version) {
		return type(name, language, version, Opcodes.ACC_PUBLIC, "api/Language");
	}

	private static String manifest(String kind, String version) {
		return "Manifest-Version: 1.0\r\n" + (kind == null ? "" : "FMLModType: " + kind + "\r\n")
				+ (version == null ? "" : "Implementation-Version: " + version + "\r\n") + "\r\n";
	}

	/** A library that brings the language {@code language}, its class in the package {@code lang}. */
	static TestJars library(String language, String version) {
		return TestJars.create().text(MANIFEST, manifest("LIBRARY", version)).text(SERVICE, "# one\nlang.Loader # it\n\n")
				.bytes("lang/Loader.class", type("lang/Loader", language, null));
	}

	private static String entry(String artifact, String version, String range) {
		return "{\"identifier\": {\"group\": \"lib\", \"artifact\": \"" + artifact + "\"}, \"version\": {\"range\": \"" + range
				+ "\", \"artifactVersion\": \"" + version + "\"}, \"path\": \"META-INF/jars/" + artifact + ".jar\"}";
	}

	private static TestJars bundling(TestJars jar, Map<String, TestJars> inner) throws IOException {
		List<String> entries = new ArrayList<>();
		for (Map.Entry<String, TestJars> one : inner.entrySet()) {
			entries.add(entry(one.getKey(), "1.0", "[1,)"));
			jar.bytes("META-INF/jars/" + one.getKey() + ".jar", one.getValue().toBytes());
		}
		return jar.text(BUNDLE, "{\"jars\": [" + String.join(",", entries) + "]}");
	}

	private static TestJars mod(String id, String more) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, more));
	}

	private void add(String name, TestJars jar) throws IOException {
		Path file = jar.write(folder.resolve(name));
		assertTrue(Discovery.isCandidate(file, TestPlatform.PLATFORM), name);
		discovery.add(file);
	}

	private List<String> languages() {
		return discovery.languages(all()).stream().map(one -> one.name() + " " + one.version() + " from " + one.source()).toList();
	}

	private List<String> ids() {
		return discovery.mods().stream().map(mod -> mod.file().first().id()).toList();
	}

	private List<String> reasons() {
		return discovery.refused().stream().map(Discovery.Refused::reason).toList();
	}

	/** The names of the jars for the class path, each told by a file only it has. */
	private List<String> classPath(List<Candidate> loaded, Map<Candidate, String> broken) throws IOException {
		List<String> names = new ArrayList<>();
		for (Discovery.Library library : discovery.libraries(loaded, broken)) {
			try (ZipFile zip = new ZipFile(library.path().toFile())) {
				names.add(zip.stream().map(one -> one.getName()).filter(one -> one.startsWith("is/")).map(one -> one.substring(3)).findFirst().orElse("?"));
			}
		}
		return names;
	}

	private List<Candidate> all() {
		return discovery.mods().stream().map(ModJar::candidate).toList();
	}

	@Test
	void aLibraryThatBringsALanguageGoesOnTheClassPath() throws IOException {
		add("kotlin.jar", library("kotlin", "2.5").text("is/language", ""));
		assertEquals(List.of(), reasons());
		assertEquals(List.of("kotlin 2.5 from kotlin.jar"), languages());
		assertEquals(Map.of("javafml", "3", "kotlin", "2.5"), discovery.loaders(all()).versions());
		Discovery.Language language = discovery.languages(all()).get(0);
		assertEquals("lang.Loader", language.provider());
		assertEquals("2.5", language.packageVersion());
		assertEquals(List.of("lang"), language.packages());
		assertEquals(List.of("language"), classPath(List.of(), new HashMap<>()));
		assertEquals(language.jar(), discovery.libraries(List.of(), new HashMap<>()).get(0).path());
		assertEquals(cache.sha256(folder.resolve("kotlin.jar")), TranslationCache.nestedSha(language.jar()));
	}

	/** The copy in the cache is that content's, whether or not the index says whose: a launch with it writes nothing. */
	@Test
	void aLibraryThatIsInTheCacheIsNotWrittenThereAgain() throws IOException {
		add("kotlin.jar", library("kotlin", "2.5"));
		Path stored = discovery.languages(all()).get(0).jar();
		// The index is not saved, as where a launch couldn't, and a file is where the cache writes first.
		TranslationCache next = new TranslationCache(folder.resolve("game"), true, true);
		Files.delete(next.root().resolve("tmp"));
		Files.writeString(next.root().resolve("tmp"), "in the way");
		discovery = new Discovery(TestPlatform.PLATFORM, next);
		discovery.add(folder.resolve("kotlin.jar"));
		assertEquals(stored, discovery.languages(all()).get(0).jar());
	}

	@Test
	void aDamagedCopyOfALibraryIsWrittenAgain() throws IOException {
		add("kotlin.jar", library("kotlin", "2.5"));
		Path stored = discovery.languages(all()).get(0).jar();
		Files.write(stored, new byte[] {1});
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
		discovery.add(folder.resolve("kotlin.jar"));
		assertEquals(stored, discovery.languages(all()).get(0).jar());
		assertArrayEquals(Files.readAllBytes(folder.resolve("kotlin.jar")), Files.readAllBytes(stored));
	}

	@Test
	void aVersionWrittenIntoTheClassGoesBeforeTheManifests() throws IOException {
		add("kotlin.jar", library("kotlin", "2.5").bytes("lang/Loader.class", type("lang/Loader", "kotlin", "7")));
		assertEquals(List.of("kotlin 7 from kotlin.jar"), languages());
		assertEquals("2.5", discovery.languages(all()).get(0).packageVersion());
	}

	/** As Kotlin for Forge is made: a jar that only carries the language, its libraries and a mod. */
	@Test
	void whatALibraryCarriesIsAllThere() throws IOException {
		add("kff.jar", bundling(TestJars.create().text(MANIFEST, manifest("LIBRARY", null)).text("is/carrier", ""), Map.of(
				"language", library("kotlin", "6").text("is/language", ""),
				"helpers", TestJars.create().text(MANIFEST, manifest("GAMELIBRARY", null)).text("is/helpers", ""),
				"mod", mod("kotlinmod", "modLoader = \"kotlin\""))));
		assertEquals(List.of(), reasons());
		assertEquals(List.of("kotlin 6 from kff.jar > language.jar"), languages());
		assertEquals(List.of("kotlinmod"), ids());
		assertEquals(List.of("language", "carrier", "helpers"), classPath(List.of(), new HashMap<>()));
		assertTrue(discovery.libraries(all(), new HashMap<>()).stream().allMatch(library -> library.parent() == null));
	}

	/** As Kotlin Lang Forge is made: it describes a mod, which the platform doesn't list, as the jar is a library. */
	@Test
	void aLibraryThatDescribesAModAndBringsALanguageIsNoMod() throws IOException {
		TestJars language = library("klf", "2").text(TestPlatform.METADATA, TestPlatform.toml("klf", "")).text("is/language", "");
		add("klf.jar", bundling(language, Map.of("stdlib", TestJars.create().text("is/stdlib", ""))));
		add("outer.jar", bundling(mod("outer", ""), Map.of("other", library("inner", "1").text(TestPlatform.METADATA, TestPlatform.toml("inner", "")))));
		assertEquals(List.of(), reasons());
		assertEquals(List.of("outer"), ids());
		assertEquals(List.of("inner 1 from outer.jar > other.jar", "klf 2 from klf.jar"), languages());
		assertEquals(List.of("?", "language", "stdlib"), classPath(all(), new HashMap<>()));
		assertEquals(List.of("language", "stdlib"), classPath(List.of(), new HashMap<>()));
	}

	/** The platform looks for languages only among its libraries, so these don't bring one. */
	@Test
	void whatIsNoLibraryBringsNoLanguage() throws IOException {
		add("plain.jar", mod("plain", "").text(SERVICE, "lang.Loader").bytes("lang/Loader.class", type("lang/Loader", "kotlin", "1")));
		add("game.jar", bundling(mod("game", ""), Map.of("lib",
				TestJars.create().text(MANIFEST, manifest("GAMELIBRARY", "1")).text(SERVICE, "lang.Loader").text("is/lib", ""))));
		add("unread.jar", TestJars.create().text(SERVICE, "lang.Loader").bytes("lang/Loader.class", type("lang/Loader", "kotlin", "1")));
		assertEquals(List.of("plain", "game"), ids());
		assertEquals(List.of(), languages());
		assertEquals(List.of("lib"), classPath(all(), new HashMap<>()));
		assertEquals(List.of("the jar can't be used: it brings a mod language, but its manifest doesn't call it a library, so the platform wouldn't read it"),
				reasons());
	}

	private String refusal(TestJars jar) throws IOException {
		Discovery alone = new Discovery(TestPlatform.PLATFORM, cache);
		Path file = jar.write(folder.resolve("broken.jar"));
		alone.add(file);
		assertEquals(List.of(), alone.languages(List.of()));
		assertEquals(List.of(), alone.libraries(List.of(), new HashMap<>()));
		return alone.refused().get(0).reason();
	}

	private static TestJars broken(byte[] loader) {
		TestJars jar = library("kotlin", "1");
		return loader == null ? jar : jar.bytes("lang/Loader.class", loader);
	}

	@Test
	void aLanguageThatCantBeToldWithoutRunningItIsRefused() throws IOException {
		assertEquals(REFUSED + "lang.Missing isn't in it or can't be read", refusal(library("kotlin", "1").text(SERVICE, "lang.Missing")));
		assertEquals(REFUSED + "lang.Loader isn't in it or can't be read", refusal(broken(new byte[] { 1, 2, 3 })));
		assertEquals(REFUSED + "lang.Loader isn't in it or can't be read", refusal(broken(TestJars.classWithAnOversizedAttribute("lang/Loader"))));
		for (String name : List.of("no class", "lang..Loader", "../Loader", "lang.1", "a".repeat(600))) {
			assertEquals(REFUSED + "its list of them names what is no class", refusal(library("kotlin", "1").text(SERVICE, name)), name);
		}
		String many = IntStream.range(0, 17).mapToObj(i -> "lang.Loader" + i).collect(Collectors.joining("\n"));
		assertEquals(REFUSED + "it lists more than 16", refusal(library("kotlin", "1").text(SERVICE, many)));
		assertTrue(refusal(library("kotlin", "1").text(SERVICE, "#".repeat(20_000))).contains(SERVICE));
		assertEquals(REFUSED + "lang.Loader is no class that can be made",
				refusal(broken(type("lang/Loader", "kotlin", null, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "api/Language"))));
		assertEquals(REFUSED + "lang.Loader is no class that can be made", refusal(broken(type("lang/Loader", "kotlin", null, 0, "api/Language"))));
		assertEquals(REFUSED + "lang.Loader is none", refusal(broken(type("lang/Loader", "kotlin", null, Opcodes.ACC_PUBLIC))));
		for (String name : new String[] { null, " ", "n".repeat(65) }) {
			assertEquals(REFUSED + "lang.Loader doesn't give its name in a way that can be read without running it",
					refusal(broken(type("lang/Loader", name, null))), name);
		}
		assertEquals(REFUSED + "kotlin names no version", refusal(library("kotlin", null)));
	}

	/** The platform asks the loader, so the manifest only says something where the loader takes its version from there. */
	@Test
	void theManifestGivesTheVersionOnlyWhereTheLoaderTakesItFromThere() throws IOException {
		String unread = REFUSED + "lang.Loader doesn't give its version in a way that can be read without running it";
		List<Consumer<MethodVisitor>> others = List.of(ModLanguagesTest::workedOut, method -> {
			lookedUp(method);
			method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "trim", "()Ljava/lang/String;", false);
		}, method -> method.visitFieldInsn(Opcodes.GETSTATIC, "lang/Loader", "VERSION", "Ljava/lang/String;"), method -> {
			method.visitTypeInsn(Opcodes.NEW, "java/lang/String");
			method.visitInsn(Opcodes.DUP);
			method.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", "()V", false);
		});
		for (Consumer<MethodVisitor> version : others) {
			assertEquals(unread, refusal(broken(type("lang/Loader", "java/lang/Object", "kotlin", version, Opcodes.ACC_PUBLIC, "api/Language"))));
		}
		assertEquals(unread, refusal(broken(type("lang/Loader", "gone/Base", "kotlin", null, Opcodes.ACC_PUBLIC, "api/Language"))));

		add("inherits.jar", library("inherits", "1").bytes("lang/Loader.class",
				type("lang/Loader", "api/Base", "inherits", null, Opcodes.ACC_PUBLIC, "api/Language")));
		add("looks.jar", library("looks", "2"));
		add("package.jar", library("package", "3").bytes("lang/Loader.class",
				type("lang/Loader", "java/lang/Object", "package", ModLanguagesTest::askedOfThePackage, Opcodes.ACC_PUBLIC, "api/Language")));
		assertEquals(List.of(), reasons());
		assertEquals(List.of("inherits 1 from inherits.jar", "looks 2 from looks.jar", "package 3 from package.jar"), languages());
	}

	@Test
	void aLanguageMayReachTheServiceThroughAnotherClass() throws IOException {
		add("own.jar", library("own", "1").bytes("lang/Loader.class", type("lang/Loader", "own", null, Opcodes.ACC_PUBLIC, "lang/Between"))
				.bytes("lang/Between.class", type("lang/Between", "x", null, Opcodes.ACC_PUBLIC, "api/Language")));
		add("outside.jar", library("outside", "1").bytes("lang/Loader.class", type("lang/Loader", "outside", null, Opcodes.ACC_PUBLIC, "other/Base")));
		assertEquals(List.of(), reasons());
		assertEquals(List.of("outside 1 from outside.jar", "own 1 from own.jar"), languages());
	}

	/** A class of nearly the size that is still parsed, all of it names that nothing uses. */
	private static byte[] large(String name) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
		for (int i = 0; i < 15; i++) writer.newConst((char) ('a' + i) + "x".repeat(60_000));
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** A library whose loader has this many interfaces in the jar before the one that makes it a language. */
	private static TestJars withInterfaces(int count, boolean large) {
		String[] names = IntStream.range(0, count + 1).mapToObj(i -> i < count ? "lang/I" + i : "api/Language").toArray(String[]::new);
		TestJars jar = library("kotlin", "1").bytes("lang/Loader.class", type("lang/Loader", "kotlin", null, Opcodes.ACC_PUBLIC, names));
		for (int i = 0; i < count; i++) {
			jar.bytes(names[i] + ".class", large ? large(names[i]) : type(names[i], "x", null, Opcodes.ACC_PUBLIC, new String[0]));
		}
		return jar;
	}

	/** A class may name thousands of interfaces, each of which would be read. */
	@Test
	void supertypesAreCountedAsEachIsRead() throws IOException {
		// The service itself is named last, so that all before it are followed.
		String[] names = IntStream.range(0, 101).mapToObj(i -> i < 100 ? "lang/I" + i : "lang/Last").toArray(String[]::new);
		TestJars jar = library("kotlin", "1").bytes("lang/Loader.class", type("lang/Loader", "kotlin", null, Opcodes.ACC_PUBLIC, names))
				.bytes("lang/Last.class", type("lang/Last", "x", null, Opcodes.ACC_PUBLIC, "api/Language"));
		for (int i = 0; i < 100; i++) jar.bytes(names[i] + ".class", type(names[i], "x", null, Opcodes.ACC_PUBLIC, new String[0]));
		assertEquals(REFUSED + "lang.Loader has more supertypes than can be followed", refusal(jar));
	}

	/** The limit is for a jar in the mods folder: each jar it bundles may hold as much again. */
	@Test
	void readingLanguagesHasALimitForEachJarInTheModsFolder() throws IOException {
		assertEquals(List.of(), reasonsOf(withInterfaces(3, true)));
		Map<String, TestJars> inner = new HashMap<>();
		for (int i = 0; i < 7; i++) inner.put("language" + i, withInterfaces(3, true).text("is/" + i, ""));
		add("many.jar", bundling(TestJars.create().text(MANIFEST, manifest("LIBRARY", null)), inner));
		assertEquals(1, reasons().size());
		assertTrue(reasons().get(0).endsWith("it brings a mod language that can't be used: telling its mod languages apart takes too much"),
				reasons().get(0));
		assertEquals(List.of(), languages());
		add("own.jar", library("own", "1"));
		assertEquals(List.of("own 1 from own.jar"), languages());
	}

	@Test
	void aJarInTheModsFolderBringsOnlySoManyLanguages() throws IOException {
		String providers = IntStream.range(0, 16).mapToObj(i -> "lang.Loader" + i).collect(Collectors.joining("\n"));
		Map<String, TestJars> inner = new HashMap<>();
		for (int i = 0; i < 5; i++) {
			TestJars jar = library("kotlin", "1").text(SERVICE, providers).text("is/" + i, "");
			for (int j = 0; j < 16; j++) jar.bytes("lang/Loader" + j + ".class", type("lang/Loader" + j, "l" + j, null));
			inner.put("language" + i, jar);
		}
		add("many.jar", bundling(TestJars.create().text(MANIFEST, manifest("LIBRARY", null)), inner));
		assertEquals(1, reasons().size());
		assertTrue(reasons().get(0).endsWith("it brings a mod language that can't be used: telling its mod languages apart takes too much"),
				reasons().get(0));
	}

	/** Whatever in a jar takes too much, it is refused alone, and those that need its mods are told. */
	@Test
	void findingWhatAJarHoldsIsFenced() throws IOException {
		discovery = new Discovery(TestPlatform.PLATFORM, cache, new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1));
		add("large.jar", bundling(TestJars.create().text(MANIFEST, manifest("LIBRARY", null)),
				Map.of("language", library("kotlin", "1"), "mod", mod("carried", ""))));
		assertEquals(List.of("the jar can't be used: checking it takes too much memory"), reasons());
		assertEquals(List.of("carried"), discovery.refused().get(0).known().stream().map(one -> one.file().first().id()).toList());
		assertEquals(List.of(), ids());
		assertEquals(List.of(), languages());
	}

	/** Its mods are still known, so that those who need them can be told what became of them. */
	@Test
	void whatARefusedLanguageJarCarriesIsKnown() throws IOException {
		add("broken.jar", bundling(library("kotlin", null), Map.of("mod", mod("carried", ""))));
		add("kindless.jar", bundling(TestJars.create().text(SERVICE, "lang.Loader"), Map.of("mod", mod("also_carried", ""))));
		assertEquals(List.of(List.of("carried"), List.of("also_carried")),
				discovery.refused().stream().map(jar -> jar.known().stream().map(one -> one.file().first().id()).toList()).toList());
		assertEquals(List.of(), ids());
	}

	private List<String> reasonsOf(TestJars jar) throws IOException {
		Discovery alone = new Discovery(TestPlatform.PLATFORM, cache);
		alone.add(jar.write(folder.resolve("alone.jar")));
		return alone.refused().stream().map(Discovery.Refused::reason).toList();
	}

	@Test
	void aBrokenLanguageLeavesOutWhatBundlesIt() throws IOException {
		add("user.jar", bundling(mod("user", ""), Map.of("language", library("kotlin", null))));
		add("carrier.jar", bundling(TestJars.create().text(MANIFEST, manifest("LIBRARY", null)),
				Map.of("language", library("kotlin", null), "mod", mod("carried", ""))));
		String problem = "its bundled jar language.jar can't be used: it brings a mod language that can't be used: kotlin names no version";
		assertEquals(List.of(problem), List.copyOf(discovery.unsupported().values()));
		assertEquals(List.of("the jar can't be used: " + problem), reasons());
		assertEquals(List.of(), ids());
		assertEquals(List.of(), languages());
	}

	@Test
	void ofSeveralWithOneNameTheNewestIsTaken() throws IOException {
		add("old.jar", library("kotlin", "1.9").text("is/old", ""));
		add("new.jar", library("kotlin", "1.10").text("is/new", ""));
		assertEquals(List.of("kotlin 1.10 from new.jar"), languages());
		assertEquals(List.of("new"), classPath(List.of(), new HashMap<>()));
		assertEquals(List.of("The mod language kotlin is in new.jar (1.10, which is used) and in old.jar (1.9)"), discovery.warnings(all()));
	}

	/** The bundled one is a library that a mod counts on all the same, as on NeoForge; its classes come last. */
	@Test
	void ofTwoEquallyNewTheOneInTheModsFolderIsTaken() throws IOException {
		add("aaa.jar", bundling(mod("aaa", ""), Map.of("language", library("kotlin", "1").text("is/bundled", ""))));
		add("zzz.jar", library("kotlin", "1").text("is/own", ""));
		assertEquals(List.of("kotlin 1 from zzz.jar"), languages());
		assertEquals(List.of("own", "bundled"), classPath(all(), new HashMap<>()));
	}

	/** Its older class would be on the class path for the one language, and might be taken for the other. */
	@Test
	void aJarOfWhichOnlyOneLanguageIsReplacedIsNotUsed() throws IOException {
		for (List<String> order : List.of(List.of("old", "new"), List.of("new", "old"))) {
			discovery = new Discovery(TestPlatform.PLATFORM, cache);
			for (String name : order) {
				if (name.equals("new")) add("new.jar", library("kotlin", "2").text("is/new", ""));
				else add("old.jar", library("kotlin", "1").text(SERVICE, "lang.Loader\nlang.Alpha")
						.bytes("lang/Alpha.class", type("lang/Alpha", "alpha", null)).text("is/old", ""));
			}
			assertEquals(List.of("kotlin 2 from new.jar"), languages(), order.toString());
			assertEquals(List.of("new"), classPath(List.of(), new HashMap<>()), order.toString());
			assertEquals(Map.of("alpha", "old.jar brings it, but also an older or other kotlin than new.jar, which is used"),
					discovery.loaders(List.of()).missing(), order.toString());
			assertEquals(List.of("old.jar isn't used: of the mod languages it brings, new.jar replaces kotlin, and it can't be used for the others alone"),
					discovery.warnings(List.of()), order.toString());
		}
	}

	@Test
	void thePlatformsOwnLanguagesAreNotReplaced() throws IOException {
		add("java.jar", library("javafml", "99").text("is/java", ""));
		assertEquals(List.of(), reasons());
		assertEquals(List.of(), languages());
		assertEquals(Map.of("javafml", "3"), discovery.loaders(all()).versions());
		assertEquals(List.of(), classPath(List.of(), new HashMap<>()));
		assertEquals(List.of("java.jar brings the mod language javafml, which the platform has itself: that one is used"), discovery.warnings(all()));
	}

	/** Of one library's copies the platform takes one, whatever languages the others bring. */
	@Test
	void ofBundledCopiesOfOneLibraryOnlyTheOneUsedCounts() throws IOException {
		byte[] old = library("kotlin", "9").text("is/old", "").toBytes();
		byte[] current = library("kotlin", "2").text("is/current", "").toBytes();
		add("a.jar", mod("mod_a", "").text(BUNDLE, "{\"jars\": [" + entry("language", "1.0", "[1,2)") + "]}").bytes("META-INF/jars/language.jar", old));
		add("b.jar", mod("mod_b", "").text(BUNDLE, "{\"jars\": [" + entry("language", "2.0", "[2,)") + "]}").bytes("META-INF/jars/language.jar", current));
		assertEquals(List.of("kotlin 2 from b.jar > language.jar"), languages());
		Map<Candidate, String> broken = new HashMap<>();
		assertEquals(List.of("current"), classPath(all(), broken));
		assertEquals(List.of("mod_a"), broken.keySet().stream().map(one -> one.file().first().id()).toList());
		assertTrue(broken.values().iterator().next().startsWith("a.jar > language.jar asks for lib:language"), broken.toString());
		// The mod is told, so there is nothing more to warn of.
		assertEquals(List.of(), discovery.warnings(all()));
	}

	// What a mod bundles goes with it, its language too; what a language jar that is no mod bundles is always there.
	@Test
	void whatCameWithAModThatIsLeftOutGoesWithIt() throws IOException {
		add("user.jar", bundling(mod("user", ""), Map.of("language", library("kotlin", "1").text("is/language", ""), "stdlib",
				TestJars.create().text("is/stdlib", ""))));
		add("own.jar", bundling(library("own", "1").text("is/own", ""), Map.of("helper", TestJars.create().text("is/helper", ""))));
		assertEquals(List.of("own 1 from own.jar"), discovery.languages(List.of()).stream()
				.map(one -> one.name() + " " + one.version() + " from " + one.source()).toList());
		assertEquals(List.of("own", "helper"), classPath(List.of(), new HashMap<>()));
		assertEquals(List.of("language", "own", "helper", "stdlib"), classPath(all(), new HashMap<>()));
	}

	@Test
	void aLibraryNoModBringsLeavesNoModOutWhenNoCopyFits() throws IOException {
		add("klf.jar", library("klf", "1").text(BUNDLE, "{\"jars\": [" + entry("stdlib", "1.0", "[1,2)") + "]}")
				.bytes("META-INF/jars/stdlib.jar", TestJars.create().text("is/old", "").toBytes()));
		add("kff.jar", library("kff", "1").text(BUNDLE, "{\"jars\": [" + entry("stdlib", "2.0", "[2,)") + "]}")
				.bytes("META-INF/jars/stdlib.jar", TestJars.create().text("is/new", "").toBytes()));
		Map<Candidate, String> broken = new HashMap<>();
		assertEquals(List.of("?", "?", "new"), classPath(List.of(), broken));
		assertEquals(Map.of(), broken);
		assertEquals(1, discovery.warnings(all()).size());
		assertTrue(discovery.warnings(all()).get(0).startsWith("klf.jar > stdlib.jar asks for lib:stdlib"), discovery.warnings(all()).get(0));
	}

	/** What was redirected in a damaged copy would be kept under the hash of the jar it should be. */
	@Test
	void theCallsOfALanguageDamagedMeanwhileAreNotKept() throws IOException {
		add("calls.jar", library("calls", "1"));
		Path calls = discovery.languages(all()).get(0).jar();
		Files.write(calls, DamagedCopyTest.zeroed(Files.readAllBytes(calls), "lang/Loader.class"));
		assertTrue(assertThrows(IOException.class, () -> LanguageOverlay.of(calls, TestPlatform.PLATFORM, cache, "build")).getMessage()
				.contains("changed while it was read"));
	}

	@Test
	void theCallsOfALanguagesClassesAreRedirectedBeforeIt() throws IOException {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "lang/Container", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "find", "(Ljava/lang/ModuleLayer;)Ljava/util/Optional;", null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitLdcInsn("id");
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ModuleLayer", "findModule", "(Ljava/lang/String;)Ljava/util/Optional;", false);
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		add("calls.jar", library("calls", "1").bytes("lang/Container.class", writer.toByteArray()));
		add("plain.jar", library("plain", "1"));
		Path calls = discovery.languages(all()).get(0).jar();
		Path overlay = LanguageOverlay.of(calls, TestPlatform.PLATFORM, cache, "build").keep(cache);
		try (ZipFile zip = new ZipFile(overlay.toFile())) {
			assertEquals(List.of("lang/Container.class"), zip.stream().map(one -> one.getName()).filter(one -> one.endsWith(".class")).toList());
			String rewritten = new String(zip.getInputStream(zip.getEntry("lang/Container.class")).readAllBytes(), StandardCharsets.ISO_8859_1);
			assertTrue(rewritten.contains("ours/Layers") && rewritten.contains("(Ljava/lang/ModuleLayer;Ljava/lang/String;)Ljava/util/Optional;"), rewritten);
		}
		assertEquals(overlay, LanguageOverlay.of(calls, TestPlatform.PLATFORM, cache, "build").keep(cache));
		assertTrue(Files.isRegularFile(overlay));
		assertNull(LanguageOverlay.of(discovery.languages(all()).get(1).jar(), TestPlatform.PLATFORM, cache, "build").keep(cache));
		// Another build of Fabricated-FML redirects again, to what it has by then.
		assertNotEquals(overlay, LanguageOverlay.of(calls, TestPlatform.PLATFORM, cache, "another").keep(cache));
	}
}
