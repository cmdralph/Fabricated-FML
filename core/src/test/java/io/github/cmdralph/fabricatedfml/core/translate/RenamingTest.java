package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** The jars of a platform whose mods don't have the game's names, written again before anything is made of them. */
class RenamingTest {
	/** {@code m_2_} is called differently by the two classes that declare it, so who owns a call of it has to be found. */
	private static final String TABLE = """
			names 1
			c game/Level game/class_1
			c game/Screen game/class_2
			c game/Other game/class_3
			m m_2_ method_3
			o game/Level m_2_ ()V method_2
			o game/Other m_2_ ()V method_3
			x game/class_2
			""";
	private static final String OBJECT = "java/lang/Object";
	private static final String TOML = "META-INF/mods.toml";
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";

	@TempDir
	Path folder;
	/** The game's classes, by the names that run. */
	private final Map<String, byte[]> game = new HashMap<>();
	/** Done when the game is asked for this class, which happens while the jar that names it is written again. */
	private final Map<String, Runnable> meanwhile = new HashMap<>();
	private Path forge;
	private TranslationCache cache;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		game.put("game/class_1", type("game/class_1", OBJECT));
		game.put("game/class_3", type("game/class_3", OBJECT));
		forge = TestJars.create().bytes("forge/Base.class", type("forge/Base", "game/class_1")).write(folder.resolve("forge.jar"));
	}

	private static byte[] type(String name, String superName) {
		return type(name, superName, writer -> {
		});
	}

	private static byte[] type(String name, String superName, Consumer<ClassWriter> body) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, null);
		body.accept(writer);
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** A class with a method that calls {@code m_2_} on the class itself, so on what it inherits. */
	private static byte[] calling(String name, String superName) {
		return type(name, superName, writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
			code.visitCode();
			code.visitVarInsn(Opcodes.ALOAD, 0);
			code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, name, "m_2_", "()V", false);
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(1, 1);
			code.visitEnd();
		});
	}

	private static byte[] ofTheClient(String name) {
		return type(name, OBJECT, writer -> {
			AnnotationVisitor mark = writer.visitAnnotation("Lnet/minecraftforge/api/distmarker/OnlyIn;", true);
			mark.visitEnum("value", "Lnet/minecraftforge/api/distmarker/Dist;", "CLIENT");
			mark.visitEnd();
		});
	}

	/** A listener that EventBus refuses: it is private. */
	private static byte[] refused(String name) {
		return type(name, OBJECT, writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PRIVATE, "on", "()V", null, null);
			code.visitAnnotation("Lnet/minecraftforge/eventbus/api/SubscribeEvent;", true).visitEnd();
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 1);
			code.visitEnd();
		});
	}

	private static TestJars mod(String id) {
		return TestJars.create().text(TOML, "modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\nlicense = \"MIT\"\n[[mods]]\nmodId = \"" + id
				+ "\"\nversion = \"1.0\"\n");
	}

	private static TestJars bundling(TestJars jar, String name, TestJars bundled) throws IOException {
		return jar.bytes("META-INF/jarjar/" + name, bundled.toBytes()).text(BUNDLE, "{\"jars\":[{\"identifier\":{\"group\":\"g\",\"artifact\":\"lib\"},"
				+ "\"version\":{\"range\":\"[1,)\",\"artifactVersion\":\"1\"},\"path\":\"META-INF/jarjar/" + name + "\",\"isObfuscated\":false}]}");
	}

	private Path jar(String name, TestJars jar) throws IOException {
		return jar.write(folder.resolve("mods").resolve(name));
	}

	private Renaming renaming(boolean client, long maxCopy) {
		ClassBytesSource classes = name -> {
			Runnable then = meanwhile.remove(name);
			if (then != null) then.run();
			return game.get(name);
		};
		return new Renaming(cache, TABLE, "build", client, classes, List.of(forge), maxCopy);
	}

	private Discovery renamed(boolean client, Path... jars) throws IOException {
		return renamed(renaming(client, 1L << 20), client, jars);
	}

	private Discovery renamed(Renaming renaming, boolean client, Path... jars) throws IOException {
		Discovery discovery = new Discovery(TestPlatform.FORGE, cache, client);
		for (Path jar : jars) discovery.add(jar);
		discovery.rename(renaming);
		return discovery;
	}

	private static ModJar only(Discovery discovery, String id) {
		return discovery.mods().stream().filter(mod -> mod.file().first().id().equals(id)).findFirst()
				.orElseThrow(() -> new AssertionError(String.valueOf(discovery.refused())));
	}

	private static byte[] entry(Path jar, String name) throws IOException {
		try (var zip = new java.util.zip.ZipFile(jar.toFile())) {
			var entry = zip.getEntry(name);
			return entry == null ? null : zip.getInputStream(entry).readAllBytes();
		}
	}

	/** What the methods of a class in a jar call, as {@code owner.name}. */
	private static List<String> calls(Path jar, String name) throws IOException {
		ClassNode node = new ClassNode();
		new ClassReader(entry(jar, name + ".class")).accept(node, 0);
		List<String> calls = new ArrayList<>();
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode each : method.instructions) {
				if (each instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
			}
		}
		return calls;
	}

	/** The files of the cache that outlive a launch, each with when it was written. */
	private Map<String, String> stored() throws IOException {
		Map<String, String> files = new LinkedHashMap<>();
		for (String dir : List.of("entries", "nested")) {
			try (Stream<Path> all = Files.walk(cache.root().resolve(dir))) {
				for (Path file : all.filter(Files::isRegularFile).sorted().toList()) files.put(file.toString(), TranslationCache.stamp(file));
			}
		}
		return files;
	}

	@Test
	void aJarIsReadFromItsCopyAndStaysWhatItWas() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "forge/Base")).text("assets/a.txt", "kept"));
		byte[] before = Files.readAllBytes(jar);
		Discovery discovery = renamed(true, jar);
		ModJar mod = only(discovery, "alpha");
		assertEquals(jar, mod.found());
		assertEquals(cache.sha256(jar), mod.sha256());
		assertTrue(mod.path().startsWith(cache.root()), mod.path().toString());
		// Through the platform's class to the game's, which is asked by the name that runs.
		assertEquals(List.of("a/Machine.method_2"), calls(mod.path(), "a/Machine"));
		assertArrayEquals("kept".getBytes(), entry(mod.path(), "assets/a.txt"));
		assertArrayEquals(before, Files.readAllBytes(jar));
		assertEquals(List.of(), discovery.warnings(List.of(mod.candidate())));
		assertTrue(discovery.isAsFound(mod));
		Files.writeString(jar, "another jar by now");
		assertFalse(discovery.isAsFound(mod));
	}

	@Test
	void whatAModBundlesAndWhatIsNoModIsWrittenAgainToo() throws IOException {
		TestJars library = TestJars.create().bytes("lib/Helper.class", calling("lib/Helper", "game/Level"));
		Path jar = jar("a.jar", bundling(mod("alpha"), "lib.jar", library));
		Discovery discovery = renamed(true, jar);
		Candidate a = only(discovery, "alpha").candidate();
		List<Discovery.Library> libraries = discovery.libraries(List.of(a), new HashMap<>());
		assertEquals(1, libraries.size());
		Path copy = libraries.get(0).path();
		assertEquals(List.of("lib/Helper.method_2"), calls(copy, "lib/Helper"));
		assertEquals("game/class_1", new ClassReader(entry(copy, "lib/Helper.class")).getSuperName());
		// Kept under its own hash, as all that goes on the class path without being a mod.
		assertEquals(cache.sha256(copy), TranslationCache.nestedSha(copy));
		assertEquals("a.jar", discovery.origin(copy, List.of(a)).jar());
	}

	@Test
	void aMemberIsFoundThroughAnotherJarAndTheCopyIsMadeAgainWhenThatJarSaysOtherwise() throws IOException {
		Path a = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "b/Base")));
		Path b = jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Level")));
		Path first = only(renamed(true, a, b), "alpha").path();
		assertEquals(List.of("a/Machine.method_2"), calls(first, "a/Machine"));

		// An update that changes nothing that was asked about.
		jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Level")).text("changed.txt", "x"));
		Map<String, String> before = stored();
		assertEquals(first, only(renamed(true, a, b), "alpha").path());
		assertEquals(before.keySet().stream().filter(file -> file.endsWith(".jar")).count() + 1,
				stored().keySet().stream().filter(file -> file.endsWith(".jar")).count(), "only b's new copy");

		jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Other")));
		Path second = only(renamed(true, a, b), "alpha").path();
		assertNotEquals(first, second);
		assertEquals(List.of("a/Machine.method_3"), calls(second, "a/Machine"));

		// Without b nobody knows the class, and the name is the one for an owner that isn't known.
		assertEquals(List.of("a/Machine.method_3"), calls(only(renamed(true, a), "alpha").path(), "a/Machine"));
	}

	@Test
	void aLaterLaunchThatTrustsTheCacheStoresNothing() throws IOException {
		Path a = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "b/Base")).bytes("a/Listener.class", refused("a/Listener")));
		Path b = jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Level")));
		assertFalse(cache.trust("mods", true));
		Discovery first = renamed(true, a, b);
		List<Candidate> loaded = first.mods().stream().map(ModJar::candidate).toList();
		cache.endsWith("given");
		cache.finish(5);
		cache.worked().run();
		Map<String, String> before = stored();

		cache = new TranslationCache(folder.resolve("game"), true, true);
		assertTrue(cache.trust("mods", true));
		// Anything that was to be stored would end this with UnlikeLastLaunch.
		Discovery second = renamed(true, a, b);
		assertEquals(only(first, "alpha").path(), only(second, "alpha").path());
		assertEquals(first.warnings(loaded).size(), 1);
		assertEquals(first.warnings(loaded), second.warnings(second.mods().stream().map(ModJar::candidate).toList()));
		assertEquals(before, stored());
	}

	@Test
	void aCopyThatIsGoneIsMadeAgain() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "game/Level")));
		Path first = only(renamed(true, jar), "alpha").path();
		byte[] written = Files.readAllBytes(first);
		Files.delete(first);
		assertEquals(first, only(renamed(true, jar), "alpha").path());
		assertArrayEquals(written, Files.readAllBytes(first));
	}

	@Test
	void eachSideHasCopiesOfItsOwnAndADedicatedServersLackTheClientsClasses() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("a/Screens.class", ofTheClient("a/Screens")).bytes("a/Machine.class", type("a/Machine", OBJECT)));
		Discovery client = renamed(true, jar);
		assertTrue(entry(only(client, "alpha").path(), "a/Screens.class") != null);
		assertFalse(client.platform().isAbsent("a/Screens", true));
		// The client has all of the game's.
		assertFalse(client.platform().isAbsent("game/class_2", true));

		Discovery server = renamed(false, jar);
		Path copy = only(server, "alpha").path();
		assertEquals(null, entry(copy, "a/Screens.class"));
		assertTrue(entry(copy, "a/Machine.class") != null);
		assertTrue(server.platform().isAbsent("a/Screens", false));
		// The table tells which of the game's only a client has, as their names don't.
		assertTrue(server.platform().isAbsent("game/class_2", false));
		assertFalse(server.platform().isAbsent("game/class_1", false));
		assertEquals(List.of(), server.warnings(List.of(only(server, "alpha").candidate())));
	}

	@Test
	void aClassThatWasLeftOutSaysSoWhereNoJarHasIt() {
		Platform platform = TestPlatform.FORGE.withAbsent(Set.of(), Set.of("a/Screens", "b/Shared"));
		World world = new World(ClassBytesSource.EMPTY, ClassBytesSource.EMPTY, name -> name.equals("b/Shared") ? new byte[1] : null,
				new ClassTweaks(), Map.of(), name -> false, name -> false);
		assertEquals(Map.of("a/Screens", "left out"), Translator.hashes(platform, world));
	}

	private Translator.Translated translated(Discovery discovery, Platform platform) throws IOException {
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(discovery.mods().stream().map(ModJar::path).toList(), pool);
			World world = new World(game::get, ClassBytesSource.EMPTY, open, new ClassTweaks(), Map.of(), name -> false, name -> false);
			Translator translator = new Translator(platform, TranslationFixture.seams(), EnumTable.EMPTY, ChangedCalls.EMPTY, cache,
					TestPlatform.parts(false));
			return translator.translate(discovery.mods(), discovery.mods(), List.of(), open, world, Set.of()).get(0);
		}
	}

	@Test
	void theCopyIsCheckedAsItsSideHasItAndTheJarItWasMadeOfMustStillBeThere() throws IOException {
		byte[] machine = type("a/Machine", OBJECT, writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
			code.visitCode();
			code.visitMethodInsn(Opcodes.INVOKESTATIC, "a/Screens", "open", "()V", false);
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 0);
			code.visitEnd();
		});
		Path jar = jar("a.jar", mod("alpha").bytes("a/Machine.class", machine).bytes("a/Screens.class", ofTheClient("a/Screens")));
		Discovery server = renamed(false, jar);
		Translator.Translated mod = translated(server, server.platform());
		assertEquals(List.of(), mod.verdict().broken());
		assertEquals(List.of(), mod.verdict().unproven());
		// Without knowing what was left out it would read as a fault of the mod's.
		assertFalse(translated(server, TestPlatform.FORGE).verdict().unproven().isEmpty());

		Files.writeString(jar, "another jar by now");
		assertTrue(translated(server, server.platform()).lost());
	}

	@Test
	void whatIsKeptOfACopyIsKeptByWhatItHolds() {
		Candidate candidate = null;
		Path found = Path.of("mods", "a.jar");
		assertEquals("abc", new ModJar(candidate, found, "abc").content());
		assertEquals("abc def", new ModJar(candidate, Path.of("nested", "def.jar"), "abc", found).content());
	}

	@Test
	void aClassThatCantBeChangedStaysAsItIsAndThePlayerIsTold() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("a/Listener.class", refused("a/Listener")));
		Discovery discovery = renamed(true, jar);
		ModJar mod = only(discovery, "alpha");
		assertTrue(entry(mod.path(), "a/Listener.class") != null);
		List<String> warnings = discovery.warnings(List.of(mod.candidate()));
		assertEquals(1, warnings.size(), warnings.toString());
		assertTrue(warnings.get(0).startsWith("a.jar: 1 of its classes can't be changed as Test Forge changes them"), warnings.get(0));
		assertTrue(warnings.get(0).contains("a.Listener.on"), warnings.get(0));
	}

	@Test
	void aJarThatCantBeWrittenCostsTheJarThatBringsItAlone() throws IOException {
		// Two classes that would both be game/class_1.
		TestJars library = TestJars.create().bytes("game/Level.class", type("game/Level", OBJECT))
				.bytes("game/class_1.class", type("game/class_1", OBJECT));
		Path a = jar("a.jar", bundling(mod("alpha"), "lib.jar", library));
		Path b = jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", OBJECT)));
		Discovery discovery = renamed(true, a, b);
		assertEquals(List.of("beta"), discovery.mods().stream().map(mod -> mod.file().first().id()).toList());
		assertEquals(1, discovery.refused().size());
		Discovery.Refused refused = discovery.refused().get(0);
		assertEquals("a.jar", refused.file());
		assertEquals("the jar can't be used: its bundled jar lib.jar can't be used: Two of its entries would be game/class_1.class", refused.reason());
		assertEquals(List.of("alpha"), refused.known().stream().map(candidate -> candidate.file().first().id()).toList());
		assertEquals(List.of(), discovery.libraries(List.of(only(discovery, "beta").candidate()), new HashMap<>()));
	}

	@Test
	void aCopyTooLargeToBeOpenedAgainIsRefused() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("assets/large.bin", new byte[2000]));
		Discovery discovery = renamed(renaming(true, 1000), true, jar);
		assertEquals(List.of(), discovery.mods());
		assertTrue(discovery.refused().get(0).reason().contains("would be larger than"), discovery.refused().get(0).reason());
	}

	@Test
	void aJarThatChangesWhileItIsWrittenAgainIsRefusedAndNothingIsKept() throws IOException {
		Path jar = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "game/Level")));
		meanwhile.put("game/class_1", () -> {
			try {
				Files.writeString(jar, "another jar by now");
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		});
		Discovery discovery = renamed(true, jar);
		assertEquals(List.of(), discovery.mods());
		assertTrue(discovery.refused().get(0).reason().contains("changed while the game was starting"), discovery.refused().get(0).reason());
		assertEquals(Map.of(), stored());
	}

	@Test
	void nothingIsKeptOfACopyThatRestsOnAJarThatChangedMeanwhile() throws IOException {
		Path a = jar("a.jar", mod("alpha").bytes("a/Machine.class", calling("a/Machine", "b/Base")));
		Path b = jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Level")));
		// Asked of the game, which doesn't have it, before the other jars are asked.
		meanwhile.put("b/Base", () -> {
			try {
				jar("b.jar", mod("beta").bytes("b/Base.class", type("b/Base", "game/Other")));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		});
		renamed(true, a, b);
		try (Stream<Path> records = Files.walk(cache.root().resolve("entries"))) {
			for (Path record : records.filter(file -> file.endsWith("copy.json")).toList()) {
				assertFalse(Files.readString(record).contains("b/Base"), "a's copy was remembered");
			}
		}
	}
}
