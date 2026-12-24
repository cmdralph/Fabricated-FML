package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Discovery for a platform whose dialect is Forge. */
class ForgeDiscoveryTest {
	private static final Platform FORGE = TestPlatform.FORGE;
	private static final String TOML = "META-INF/mods.toml";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";
	private static final String SERVICE = "META-INF/services/api.Language";
	private static final String REFUSED = "the jar can't be used: ";

	@TempDir
	Path folder;
	private TranslationCache cache;
	private Discovery discovery;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(FORGE, cache);
	}

	private static String toml(String id, String more) {
		return "modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\nlicense = \"MIT\"\n" + more + "\n[[mods]]\nmodId = \"" + id + "\"\nversion = \"1.0\"\n";
	}

	/** @param lines of the main section, without the version of the manifest */
	private static String manifest(String... lines) {
		StringBuilder manifest = new StringBuilder("Manifest-Version: 1.0\r\n");
		for (String line : lines) manifest.append(line).append("\r\n");
		return manifest.append("\r\n").toString();
	}

	private static TestJars mod(String id) {
		return TestJars.create().text(TOML, toml(id, ""));
	}

	/** Bundles jars, given as their names and contents, each as an artifact of its own. */
	private static TestJars bundling(TestJars jar, Map<String, byte[]> bundled) {
		List<String> entries = new ArrayList<>();
		bundled.forEach((name, data) -> {
			jar.bytes("META-INF/jarjar/" + name + ".jar", data);
			entries.add("{\"identifier\":{\"group\":\"g\",\"artifact\":\"" + name + "\"},\"version\":{\"range\":\"[1,)\",\"artifactVersion\":\"1\"},"
					+ "\"path\":\"META-INF/jarjar/" + name + ".jar\",\"isObfuscated\":false}");
		});
		return jar.text(BUNDLE, "{\"jars\":[" + String.join(",", entries) + "]}");
	}

	private Path add(String name, TestJars jar) throws IOException {
		Path path = jar.write(folder.resolve(name));
		discovery.add(path);
		return path;
	}

	private List<String> ids() {
		return discovery.mods().stream().map(mod -> mod.candidate().file().first().id()).toList();
	}

	private Candidate only() {
		assertEquals(1, discovery.mods().size(), () -> String.valueOf(discovery.refused()));
		return discovery.mods().get(0).candidate();
	}

	private String refusal() {
		assertEquals(1, discovery.refused().size(), () -> ids().toString());
		return discovery.refused().get(0).reason();
	}

	@Test
	void aModsMixinsAreThoseItsManifestNamesThatEndInJson() throws IOException {
		add("a.jar", mod("alpha").text(MANIFEST, manifest("MixinConfigs: alpha.json,alpha.txt,gone.json")).text("alpha.json", "{}").text("alpha.txt", "{}"));
		assertEquals(List.of(new MixinConfig("alpha.json", List.of(), null)), only().file().mixins());
		assertEquals(Map.of(), discovery.unsupported());
	}

	@Test
	void aLibrarysMixinsAreThoseItsManifestNamesThatEndInJson() throws IOException {
		Path jar = TestJars.create().text(MANIFEST, manifest("MixinConfigs: one.json, two.txt")).text("one.json", "{}").text("two.txt", "{}")
				.write(folder.resolve("lib.jar"));
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			assertEquals(List.of(new MixinConfig("one.json", List.of(), null)), MixinConfigs.ofLibrary(archive));
		}
	}

	@Test
	void whatAModsManifestAsksOfMixinThatCantBeDoneCostsTheMod() throws IOException {
		add("a.jar", mod("alpha").text(MANIFEST, manifest("MixinConnector: a.Connector")));
		assertTrue(discovery.unsupported().values().iterator().next().contains("MixinConnector a.Connector"), discovery.unsupported()::toString);
		assertEquals(List.of("alpha"), discovery.unsupported().keySet().stream().map(jar -> jar.file().first().id()).toList());
		assertEquals(List.of(), ids());
	}

	@Test
	void aJarWhoseManifestSaysNothingForItsSizeIsRefused() throws IOException {
		add("a.jar", mod("alpha").text(MANIFEST, manifest("MixinConfigs: a.json", "Padding: " + "x".repeat(70_000))));
		assertEquals(REFUSED + "its MANIFEST.MF can't be read, or its first section is larger than 64 KiB", refusal());
		assertEquals(List.of(), ids());
	}

	@Test
	void aBundledJarWhoseManifestCantBeReadCostsTheJarAndIsNamed() throws IOException {
		byte[] inner = TestJars.create().text(MANIFEST, manifest("Padding: " + "x".repeat(70_000))).toBytes();
		add("a.jar", bundling(mod("alpha"), Map.of("lib", inner)));
		assertTrue(refusal().startsWith(REFUSED + "its bundled jar lib.jar can't be used: "), refusal());
		assertEquals(List.of(), ids());
	}

	@Test
	void aJarTypeForgeDoesntKnowIsRefused() throws IOException {
		add("a.jar", mod("alpha").text(MANIFEST, manifest("FMLModType: PLUGIN")));
		assertTrue(discovery.unsupported().values().iterator().next().contains("FMLModType PLUGIN, which Forge doesn't know"),
				discovery.unsupported()::toString);
		add("b.jar", TestJars.create().text(MANIFEST, manifest("FMLModType: mod")));
		assertTrue(refusal().contains("FMLModType mod, which Forge doesn't know"), refusal());
		assertEquals(List.of(), ids());
	}

	@Test
	void aDedicatedServerLeavesOutAJarThatIsForTheClientOnlyWithAllItBundles() throws IOException {
		discovery = new Discovery(FORGE, cache, false);
		Path jar = bundling(TestJars.create().text(TOML, toml("shades", "clientSideOnly = true")).text("META-INF/coremods.json", "{}"),
				Map.of("inner", mod("inner").toBytes())).write(folder.resolve("shades.jar"));
		discovery.add(jar);
		add("a.jar", mod("alpha"));
		assertEquals(List.of("alpha"), ids());
		assertEquals(List.of(), discovery.refused());
		assertEquals(Map.of(), discovery.unsupported());
		assertEquals(List.of(), discovery.files());
		assertEquals(List.of("shades.jar isn't loaded: it says it is for the client only, and this is a dedicated server"),
				discovery.warnings(List.of()));
	}

	@Test
	void aClientTakesAJarThatIsForTheClientOnly() throws IOException {
		add("shades.jar", TestJars.create().text(TOML, toml("shades", "clientSideOnly = true")));
		assertEquals(List.of("shades"), ids());
		assertEquals(List.of(), discovery.warnings(List.of()));
	}

	@Test
	void aServerTakesABundledModThatSaysItIsForTheClientOnly() throws IOException {
		discovery = new Discovery(FORGE, cache, false);
		byte[] inner = TestJars.create().text(TOML, toml("shades", "clientSideOnly = true")).toBytes();
		add("a.jar", bundling(mod("alpha"), Map.of("shades", inner)));
		assertEquals(List.of("alpha", "shades"), ids());
	}

	@Test
	void whatABundledJarIsDependsOnWhatItSaysAndOnTheJarAroundIt() throws IOException {
		byte[] plain = TestJars.create().text("x.txt", "").toBytes();
		byte[] library = TestJars.create().text(MANIFEST, manifest("FMLModType: LIBRARY")).text(TOML, toml("unread", "")).toBytes();
		byte[] described = mod("inner").toBytes();
		add("a.jar", bundling(mod("alpha"), new LinkedHashMap<>(Map.of("plain", plain, "library", library, "described", described))));
		// The mod and the one bundled with a mods.toml: a library's mods are none.
		assertEquals(List.of("alpha", "inner"), ids().stream().sorted().toList());
		JarTree tree = discovery.mods().stream().map(ModJar::candidate).filter(mod -> !mod.nested()).findFirst().orElseThrow().tree();
		Map<String, Boolean> listed = new LinkedHashMap<>();
		tree.bundled().forEach(one -> listed.put(one.entry().artifact(), one.jar().game()));
		assertEquals(Map.of("plain", true, "library", false, "described", true), listed);
	}

	/** A class that is a mod language and gives only its name, as Forge's languages do. */
	private static byte[] language(String type, String name) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, type, null, "java/lang/Object", new String[] {"api/Language"});
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		method = writer.visitMethod(Opcodes.ACC_PUBLIC, "name", "()Ljava/lang/String;", null, null);
		method.visitCode();
		method.visitLdcInsn(name);
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	private static TestJars provider(String name, String manifest) {
		return TestJars.create().text(MANIFEST, manifest).text(SERVICE, "lang." + name + ".Loader\n")
				.bytes("lang/" + name + "/Loader.class", language("lang/" + name + "/Loader", name));
	}

	@Test
	void aLanguagesVersionIsWhatItsManifestGivesItsPackage() throws IOException {
		add("a.jar", provider("own", manifest("FMLModType: LANGPROVIDER", "Implementation-Version: 9.0")
				+ "Name: lang/own/\r\nImplementation-Version: 4.2\r\n\r\n"));
		add("b.jar", provider("main", manifest("FMLModType: LIBRARY", "Implementation-Version: 3.1")));
		add("c.jar", provider("none", manifest("FMLModType: LANGPROVIDER")));
		assertEquals(List.of(), discovery.refused());
		assertEquals(Map.of("own", "4.2", "main", "3.1", "none", "47"),
				discovery.languages(List.of()).stream().collect(Collectors.toMap(Discovery.Language::name, Discovery.Language::version)));
	}

	@Test
	void mixinIsShownAllLibrariesButPluginsAndWhatTheyBundle() throws IOException {
		add("a.jar", bundling(mod("alpha"), Map.of("plain", TestJars.create().text("plain", "").toBytes(),
				"plugin", TestJars.create().text(MANIFEST, manifest("FMLModType: LIBRARY")).toBytes())));
		add("b.jar", bundling(provider("own", manifest("FMLModType: LANGPROVIDER")), Map.of("below", TestJars.create().text("below", "").toBytes(),
				"game", TestJars.create().text(MANIFEST, manifest("FMLModType: GAMELIBRARY")).toBytes())));
		Map<String, Boolean> shown = new HashMap<>();
		List<Candidate> loaded = discovery.mods().stream().map(ModJar::candidate).toList();
		discovery.libraries(loaded, new HashMap<>())
				.forEach(library -> shown.put(discovery.origin(library.path(), loaded).source().replaceAll(".* > ", ""), library.mixes()));
		assertEquals(Map.of("b.jar", false, "plain.jar", true, "plugin.jar", false, "below.jar", false, "game.jar", true), shown);
	}

	@Test
	void aLanguageThatDoesntSayItIsAPluginIsNotRead() throws IOException {
		add("a.jar", provider("own", manifest("FMLModType: GAMELIBRARY")));
		assertEquals(REFUSED + "it is a library and no mod, which isn't supported yet", refusal());
		assertEquals(List.of(), discovery.languages(List.of()));
	}

	@Test
	void theModsOfAJarThatIsAlsoForFabricAreReadInForgesForm() throws IOException {
		Path jar = mod("alpha").fabricModJson(TestJars.modJson("alpha", "1.0", "")).write(folder.resolve("both.jar"));
		assertEquals(Map.of("alpha", "1.0"), Discovery.alsoFor(jar, FORGE));
		discovery.addAlongside(jar);
		assertEquals(List.of("alpha"), discovery.files().stream().map(JarTree::id).toList());
	}

	@Test
	void aDedicatedServerListsNoJarThatIsAlsoForFabricButForTheClientOnly() throws IOException {
		discovery = new Discovery(FORGE, cache, false);
		discovery.addAlongside(TestJars.create().text(TOML, toml("shades", "clientSideOnly = true"))
				.fabricModJson(TestJars.modJson("shades", "1.0", "")).write(folder.resolve("both.jar")));
		assertFalse(discovery.files().stream().anyMatch(file -> file.id().equals("shades")));
	}
}
