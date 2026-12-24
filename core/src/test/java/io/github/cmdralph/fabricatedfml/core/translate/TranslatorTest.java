package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.CacheException;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class TranslatorTest {
	private static final String OBJECT = "java/lang/Object";
	private static final Seams SEAMS = seams();

	@TempDir
	Path folder;
	private final Map<String, byte[]> game = new HashMap<>();
	private final Map<String, byte[]> fabric = new HashMap<>();
	private boolean client;
	/** A jar that the class path has between the mods' and the libraries', as what redirects a language's calls; or null. */
	private Path overlay;
	/** The mixin configs of the libraries that another file of the name goes before. */
	private Set<String> shadowed = Set.of();

	private static Seams seams() {
		try {
			return Seams.parse("{\"seams\": [{\"id\": \"level\", \"configs\": [], \"triggers\": [\"game/Level\"]}]}");
		} catch (JsonException e) {
			throw new ExceptionInInitializerError(e);
		}
	}

	private static byte[] type(String name, String annotation, Consumer<ClassWriter> body) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, OBJECT, null);
		if (annotation != null) writer.visitAnnotation(annotation, true).visitEnd();
		body.accept(writer);
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** A method that reads a static int field or calls a static method. */
	private static void uses(ClassWriter writer, String name, String owner, String member) {
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()V", null, null);
		code.visitCode();
		if (member.endsWith("()V")) {
			code.visitMethodInsn(Opcodes.INVOKESTATIC, owner, member.substring(0, member.length() - 3), "()V", false);
		} else {
			code.visitFieldInsn(Opcodes.GETSTATIC, owner, member, "I");
			code.visitInsn(Opcodes.POP);
		}
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);
		code.visitEnd();
	}

	@BeforeEach
	void world() {
		game.put("game/Level", type("game/Level", null, writer -> {
			writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "secret", "I", null, null).visitEnd();
			writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd();
		}));
		fabric.put("other/Helper", type("other/Helper", null, writer -> uses(writer, "help", "game/Level", "open")));
	}

	private Path mod(String id, String access, byte[]... classes) throws IOException {
		TestJars jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, ""));
		if (access != null) jar.text("META-INF/accesstransformer.cfg", access);
		for (byte[] one : classes) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		return jar.write(folder.resolve(id + ".jar"));
	}

	private List<Translator.Translated> translate(Path... jars) throws IOException {
		return rounds(List.of(jars)).get(0);
	}

	/** One launch that translates several times, each time with these jars. */
	@SafeVarargs
	private List<List<Translator.Translated>> rounds(List<Path>... rounds) throws IOException {
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Translator translator = new Translator(TestPlatform.PLATFORM, SEAMS, cache, TestPlatform.parts(client));
		List<List<Translator.Translated>> results = new ArrayList<>();
		for (List<Path> jars : rounds) results.add(translate(cache, translator, jars));
		cache.finish(3);
		return results;
	}

	private List<Translator.Translated> translate(TranslationCache cache, Translator translator, List<Path> jars) throws IOException {
		return translate(cache, translator, jars, mod -> true);
	}

	private List<Translator.Translated> translate(TranslationCache cache, Translator translator, List<Path> jars, Predicate<ModJar> checked)
			throws IOException {
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		for (Path jar : jars) discovery.add(jar);
		assertEquals(List.of(), discovery.refused());
		List<Discovery.Library> libraries = discovery.libraries(discovery.mods().stream().map(ModJar::candidate).toList(), new HashMap<>())
				.stream().map(library -> new Discovery.Library(library.path(), library.parent(), shadowed, library.mixes())).toList();
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(Stream.of(jars.stream(), Stream.ofNullable(overlay), libraries.stream().map(Discovery.Library::path))
					.flatMap(Function.identity()).toList(), pool);
			ClassBytesSource mods = ((ClassBytesSource) fabric::get).or(open);
			return translator.translate(discovery.mods(), discovery.mods().stream().filter(checked).toList(), libraries, open, new World(game::get, ClassBytesSource.EMPTY, mods, new ClassTweaks(), Map.of(), name -> false, name -> false), Set.of());
		}
	}

	/** All mods would be left out otherwise, each with a reason that isn't its own. */
	@Test
	void aCacheThatCantBeWrittenIsNoFaultOfTheMods() throws IOException {
		Path jar = mod("opener", "public game.Level secret\n");
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Translator translator = new Translator(TestPlatform.PLATFORM, SEAMS, cache, TestPlatform.parts(client));
		Path entries = folder.resolve("game/.fabricated-fml/cache/v1/entries");
		Files.delete(entries);
		Files.writeString(entries, "in the way");
		assertThrows(CacheException.class, () -> translate(cache, translator, List.of(jar)));
	}

	@Test
	void anAccessTransformerBecomesAnOverlayBesideTheUntouchedJar() throws IOException {
		Path jar = mod("opener", "public game.Level secret\n", type("opener/Main", "Lapi/Mod;", writer -> uses(writer, "peek", "game/Level", "secret")));
		byte[] before = Files.readAllBytes(jar);
		Translator.Translated one = translate(jar).get(0);
		assertEquals(List.of(), one.verdict().broken());
		assertEquals(List.of(), one.verdict().unproven());
		assertEquals(Set.of("game/Level"), one.verdict().triggers());
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			String text = new String(overlay.getInputStream(overlay.getEntry(one.tweaker())).readAllBytes(), StandardCharsets.UTF_8);
			assertTrue(text.startsWith("classTweaker\tv1\tofficial\n"), text);
			assertTrue(text.contains("secret"), text);
		}
		assertArrayEquals(before, Files.readAllBytes(jar));
	}

	@Test
	void aModWithoutAccessTransformersNeedsNoOverlay() throws IOException {
		Translator.Translated one = translate(mod("plain", null, type("plain/Main", "Lapi/Mod;", writer -> { }))).get(0);
		assertNull(one.overlay());
		assertNull(one.tweaker());
	}

	/** A static method that asks whether an object is a loader of the platform's, or casts it to one. */
	private static byte[] asks(String name, int... opcodes) {
		return type(name, null, writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "ask", "(Ljava/lang/Object;)V", null, null);
			code.visitCode();
			for (int opcode : opcodes) {
				code.visitVarInsn(Opcodes.ALOAD, 0);
				code.visitTypeInsn(opcode, "api/Loader");
				code.visitInsn(Opcodes.POP);
			}
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 0);
			code.visitEnd();
		});
	}

	private static List<String> calls(byte[] type) {
		List<String> calls = new ArrayList<>();
		new ClassReader(type).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				return new MethodVisitor(Opcodes.ASM9) {
					@Override
					public void visitMethodInsn(int opcode, String owner, String called, String desc, boolean isInterface) {
						calls.add(owner + "." + called + desc);
					}

					@Override
					public void visitTypeInsn(int opcode, String type) {
						calls.add(type);
					}
				};
			}
		}, 0);
		return calls;
	}

	@Test
	void aQuestionForATypeOfThePlatformsIsAnsweredInACopy() throws IOException {
		Path jar = mod("curious", null, asks("curious/Main", Opcodes.INSTANCEOF), type("curious/Other", null, writer -> { }));
		byte[] before = Files.readAllBytes(jar);
		Translator.Translated one = translate(jar).get(0);
		assertEquals(List.of(), one.verdict().broken());
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			assertEquals(List.of("ours/Loaders.is(Ljava/lang/Object;)Z"),
					calls(overlay.getInputStream(overlay.getEntry("curious/Main.class")).readAllBytes()));
			assertNull(overlay.getEntry("curious/Other.class"));
			assertNotNull(overlay.getEntry(one.tweaker()));
		}
		assertArrayEquals(before, Files.readAllBytes(jar));
		Translator.Translated again = translate(jar).get(0);
		assertTrue(again.fromCache());
		assertEquals(one.overlay(), again.overlay());
	}

	/** Java loads the one for its version where a jar says that it has several, and that is the one that counts. */
	@Test
	void ofAClassWithACopyForANewerJavaTheOneThatLoadsIsCopied() throws IOException {
		byte[] asks = asks("both/Main", Opcodes.INSTANCEOF);
		byte[] other = type("both/Main", null, writer -> uses(writer, "own", "game/Level", "open"));
		assertNull(translate(versioned("quiet", true, asks, other)).get(0).overlay());
		assertEquals(List.of("ours/Loaders.is(Ljava/lang/Object;)Z"), callsOfCopy(translate(versioned("asking", true, asks, asks)).get(0)));
		assertEquals(List.of("ours/Loaders.is(Ljava/lang/Object;)Z"), callsOfCopy(translate(versioned("plain", false, asks, other)).get(0)));
		// Told yes, it would fail where it casts.
		assertNull(translate(versioned("casting", true, asks, asks("both/Main", Opcodes.INSTANCEOF, Opcodes.CHECKCAST))).get(0).overlay());
	}

	private static List<String> callsOfCopy(Translator.Translated one) throws IOException {
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			return calls(overlay.getInputStream(overlay.getEntry("both/Main.class")).readAllBytes());
		}
	}

	private Path versioned(String id, boolean isSaid, byte[] first, byte[] newer) throws IOException {
		return TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n" + (isSaid ? "Multi-Release: true\n" : "") + "\n")
				.text(TestPlatform.METADATA, TestPlatform.toml(id, "")).bytes("both/Main.class", first).bytes("META-INF/versions/9/both/Main.class", first)
				.bytes("META-INF/versions/11/both/Main.class", newer).bytes("META-INF/versions/99/both/Main.class", first).write(folder.resolve(id + ".jar"));
	}

	/** Such a class can't be loaded by its name anyway, and beside the file it would make that a folder. */
	@Test
	void aClassBelowTheNameOfOurOwnFileIsNotCopied() throws IOException {
		Translator.Translated one = translate(mod("clash", null, asks("fabricated-fml/clash.classtweaker/X", Opcodes.INSTANCEOF),
				asks("clash/Main", Opcodes.INSTANCEOF))).get(0);
		try (ZipFile overlay = new ZipFile(one.overlay().toFile())) {
			assertEquals("fabricated-fml/clash.classtweaker", one.tweaker());
			assertEquals(List.of("clash/Main.class", one.tweaker()), overlay.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).sorted().toList());
		}
	}

	/** What says yes may be another object than the platform's, which would fail at the cast. */
	@Test
	void aModThatAlsoCastsToTheTypeKeepsItsQuestion() throws IOException {
		assertNull(translate(mod("caster", null, asks("caster/Main", Opcodes.INSTANCEOF), asks("caster/Use", Opcodes.CHECKCAST))).get(0).overlay());
	}

	@Test
	void oneModsAccessTransformerOpensTheGameForAll() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "peek", "game/Level", "secret")));
		assertEquals(1, translate(user).get(0).verdict().unproven().size());
		assertEquals(List.of(), translate(user, mod("opener", "public game.Level secret\n")).get(0).verdict().unproven());
	}

	@Test
	void theSecondTimeEverythingComesFromTheCache() throws IOException {
		Path jar = mod("again", "public game.Level secret\n", type("again/Main", "Lapi/Mod;", writer -> uses(writer, "peek", "game/Level", "gone")));
		Translator.Translated first = translate(jar).get(0);
		assertFalse(first.fromCache());
		assertEquals(1, first.verdict().unproven().size());
		Translator.Translated second = translate(jar).get(0);
		assertTrue(second.fromCache());
		assertEquals(first.verdict(), second.verdict());
		assertEquals(first.overlay(), second.overlay());
		assertEquals(first.tweaker(), second.tweaker());
	}

	@Test
	void onlyModsThatUseAChangedModAreCheckedAgain() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "ask", "other/Helper", "help()V")));
		Path alone = mod("alone", null, type("alone/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "open")));
		assertEquals(List.of(), translate(user, alone).get(0).verdict().unproven());
		fabric.put("other/Helper", type("other/Helper", null, writer -> { }));
		List<Translator.Translated> again = translate(user, alone);
		assertFalse(again.get(0).fromCache());
		assertEquals(1, again.get(0).verdict().unproven().size());
		assertTrue(again.get(1).fromCache());
	}

	@Test
	void aModIsCheckedAgainWhenAClassItMissedAppears() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "ask", "late/Helper", "help()V")));
		assertEquals(1, translate(user).get(0).verdict().unproven().size());
		fabric.put("late/Helper", type("late/Helper", null, writer -> uses(writer, "help", "game/Level", "open")));
		assertEquals(List.of(), translate(user).get(0).verdict().unproven());
	}

	@Test
	void aServerIsNotToldAboutClientCode() throws IOException {
		Path jar = mod("sided", null, type("sided/Main", "Lapi/Mod;", writer -> uses(writer, "draw", "game/client/Screen", "draw()V")));
		assertEquals(List.of(), translate(jar).get(0).verdict().unproven());
		client = true;
		assertEquals(1, translate(jar).get(0).verdict().unproven().size());
	}

	@Test
	void aBrokenAccessTransformerDisablesTheMod() throws IOException {
		assertEquals(1, translate(mod("bad", "nonsense game.Level secret\n")).get(0).verdict().broken().size());
	}

	@Test
	void anAccessTransformerThatCantBeReadDisablesTheMod() throws IOException {
		Path jar = mod("torn", "public game.Level secret\n".repeat(50));
		byte[] data = Files.readAllBytes(jar);
		byte[] name = "META-INF/accesstransformer.cfg".getBytes(StandardCharsets.UTF_8);
		int at = 0;
		while (!Arrays.equals(data, at, at + name.length, name, 0, name.length)) at++;
		data[at + name.length] = (byte) 0xff; // a deflate block type that doesn't exist
		Files.write(jar, data);
		List<String> broken = translate(jar).get(0).verdict().broken();
		assertEquals(1, broken.size());
		assertTrue(broken.get(0).startsWith("its access transformer can't be read: "), broken.get(0));
	}

	@Test
	void anAccessTransformerThatIsAFolderIsNone() throws IOException {
		Path jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("folder", "[[accessTransformers]]\nfile = \"at/\"")).text("at/", "")
				.write(folder.resolve("folder.jar"));
		assertEquals(List.of(), translate(jar).get(0).verdict().broken());
	}

	@Test
	void aDamagedClassStopsNothing() throws IOException {
		byte[] whole = type("damaged/Unused", null, writer -> uses(writer, "ask", "game/Level", "open"));
		for (int i = 10; i < whole.length; i++) {
			byte[] data = whole.clone();
			data[i] = 0;
			Path jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("damaged", "")).bytes("damaged/Unused.class", data)
					.write(folder.resolve("damaged.jar"));
			assertEquals(List.of(), translate(jar).get(0).verdict().broken(), "byte " + i);
		}
	}

	private static String bundle(String path) {
		return "{\"jars\": [{\"identifier\": {\"group\": \"lib\", \"artifact\": \"x\"}, \"version\": {\"range\": \"[1,)\", "
				+ "\"artifactVersion\": \"1.0\"}, \"path\": \"" + path + "\"}]}";
	}

	@Test
	void aBundledLibraryCountsForItsMod() throws IOException {
		byte[] library = TestJars.create()
				.bytes("lib/Listener.class", type("lib/Listener", null, writer -> uses(writer, "listen", "game/Level", "open")))
				.bytes("lib/Late.class", type("lib/Late", "Lapi/Mod;", writer -> uses(writer, "ask", "game/Level", "gone")))
				.bytes("lib/Optional.class", type("lib/Optional", null, writer -> uses(writer, "ask", "absent/Library", "x"))).toBytes();
		Path jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("outer", "")).text("META-INF/jarjar/metadata.json", bundle("x.jar"))
				.bytes("x.jar", library).write(folder.resolve("outer.jar"));
		Verdict verdict = translate(jar).get(0).verdict();
		assertEquals(Set.of("game/Level"), verdict.triggers());
		assertEquals(List.of(), verdict.broken());
		assertEquals(1, verdict.unproven().size());
		assertTrue(verdict.unproven().get(0).startsWith("a library it bundles: ") && verdict.unproven().get(0).contains("gone"), verdict.unproven().get(0));
	}

	/** A language's overlay is neither a mod nor a library, so only the class itself tells which copy of it was looked at. */
	@Test
	void aChangedCopyOfItsLibrarysClassInAnOverlayIsLookedAtAgain() throws IOException {
		byte[] present = type("lib/K", null, writer -> uses(writer, "present", "game/Level", "open"));
		byte[] library = TestJars.create().bytes("lib/K.class", present).toBytes();
		Path jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("outer", "")).text("META-INF/jarjar/metadata.json", bundle("x.jar"))
				.bytes("x.jar", library).bytes("user/Main.class", type("user/Main", "Lapi/Mod;", writer -> uses(writer, "ask", "lib/K", "present()V")))
				.write(folder.resolve("outer.jar"));
		overlay = TestJars.create().bytes("lib/K.class", present).write(folder.resolve("overlay.jar"));
		assertEquals(List.of(), problems(translate(jar).get(0)));
		assertTrue(translate(jar).get(0).fromCache());
		TestJars.create().bytes("lib/K.class", type("lib/K", null, writer -> { })).write(overlay);
		Translator.Translated changed = translate(jar).get(0);
		assertFalse(changed.fromCache());
		assertEquals(1, problems(changed).size(), problems(changed).toString());
	}

	private static List<String> problems(Translator.Translated one) {
		return Stream.concat(one.verdict().broken().stream(), one.verdict().unproven().stream()).toList();
	}

	@Test
	void aBundledLibrarysMixinsCountForItsMod() throws IOException {
		assertEquals(List.of(), translate(bringing(adds("LevelMixin", "game/Level", "added"))).get(0).verdict().broken());
		byte[] shadowing = TranslationFixture.mixin("adder/Shadowing", List.of("game/Level"),
				writer -> writer.visitField(Opcodes.ACC_PRIVATE, "gone", "I", null, null).visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd());
		List<String> broken = translate(bringing(shadowing)).get(0).verdict().broken();
		assertEquals(1, broken.size());
		assertTrue(broken.get(0).startsWith("a library it bundles: mixin adder.json"), broken.get(0));
	}

	@Test
	void whatABundledLibrarysMixinsAddIsThereForEveryMod() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "added")));
		assertEquals(1, translate(user, bringing(adds("LevelMixin", "game/Level", "other"))).get(0).verdict().unproven().size());
		assertEquals(List.of(), translate(user, bringing(adds("LevelMixin", "game/Level", "added"))).get(0).verdict().unproven());
	}

	/** A config that is never registered runs no mixin: no mod is passed for what it adds, nor refused for what it lacks. */
	@Test
	void aBundledLibrarysShadowedConfigCountsForNothing() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "added")));
		Path adds = bringing(adds("LevelMixin", "game/Level", "added"));
		assertEquals(List.of(), problems(translate(user, adds).get(0)));
		shadowed = Set.of("adder.json");
		Translator.Translated looking = translate(user, adds).get(0);
		assertFalse(looking.fromCache());
		assertEquals(1, problems(looking).size(), problems(looking).toString());
		shadowed = Set.of();
		byte[] shadowing = TranslationFixture.mixin("adder/Shadowing", List.of("game/Level"),
				writer -> writer.visitField(Opcodes.ACC_PRIVATE, "gone", "I", null, null).visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd());
		Path lacks = bringing(shadowing);
		assertEquals(1, translate(lacks).get(0).verdict().broken().size());
		shadowed = Set.of("adder.json");
		Translator.Translated loads = translate(lacks).get(0);
		assertFalse(loads.fromCache());
		assertEquals(List.of(), loads.verdict().broken());
	}

	/** Another mod's arrival may shadow a config of a mod that isn't checked again: what it added is then found anew. */
	@Test
	void whatAModNotCheckedAgainAddedIsForgottenOnceItsLibrarysConfigIsShadowed() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "added")));
		Path adds = bringing(adds("LevelMixin", "game/Level", "added"));
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Translator translator = new Translator(TestPlatform.PLATFORM, SEAMS, cache, TestPlatform.parts(client));
		assertEquals(List.of(), problems(translate(cache, translator, List.of(user, adds)).get(0)));
		shadowed = Set.of("adder.json");
		Translator.Translated looking = translate(cache, translator, List.of(user, adds), mod -> mod.file().first().id().equals("user")).get(0);
		assertEquals(1, problems(looking).size(), problems(looking).toString());
	}

	private Path bringing(byte[] mixin) throws IOException {
		String name = new ClassReader(mixin).getClassName();
		byte[] library = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMixinConfigs: adder.json\n").bytes(name + ".class", mixin)
				.text("adder.json", "{\"required\": true, \"package\": \"adder\", \"mixins\": [\"" + name.substring("adder/".length()) + "\"]}").toBytes();
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("outer", "")).text("META-INF/jarjar/metadata.json", bundle("x.jar"))
				.bytes("x.jar", library).write(folder.resolve("outer.jar"));
	}

	@Test
	void aBrokenModLeavesTheOthersInTheCache() throws IOException {
		Path user = callerOfAdded();
		// Two rounds, as when the mod that adds something turns out broken: with it, then without.
		for (int launch = 1; launch <= 3; launch++) {
			boolean cached = launch > 1;
			List<List<Translator.Translated>> rounds = rounds(List.of(user, adder("added")), List.of(user));
			for (List<Translator.Translated> round : rounds) {
				assertTrue(round.stream().allMatch(one -> one.fromCache() == cached), "launch " + launch + ": " + round);
			}
			assertEquals(0, rounds.get(0).get(0).verdict().broken().size());
			assertEquals(1, rounds.get(1).get(0).verdict().broken().size());
		}
	}

	@Test
	void aRoundUsesWhatAnEarlierOneFound() throws IOException {
		Path alone = mod("alone", null, type("alone/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "open")));
		Path broken = mod("broken", null, type("broken/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "gone")));
		assertTrue(rounds(List.of(alone, broken), List.of(alone)).get(1).get(0).fromCache());
	}

	/** A mod whose mixin gives the game's level a static-looking method of this name. */
	private Path adder(String method) throws IOException {
		byte[] mixin = type("adder/LevelMixin", null, writer -> {
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor targets = marker.visitArray("targets");
			targets.visit(null, "game/Level");
			targets.visitEnd();
			marker.visitEnd();
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, method, "()V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 1);
			code.visitEnd();
		});
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("adder", "[[mixins]]\nconfig = \"adder.json\""))
				.text("adder.json", "{\"required\": true, \"package\": \"adder\", \"mixins\": [\"LevelMixin\"]}")
				.bytes("adder/LevelMixin.class", mixin).write(folder.resolve("adder.jar"));
	}

	/** A mod that calls game.Level.added() as soon as it is loaded. */
	private Path callerOfAdded() throws IOException {
		return mod("user", null, type("user/Main", "Lapi/Mod;", writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.ACONST_NULL);
			code.visitTypeInsn(Opcodes.CHECKCAST, "game/Level");
			code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "game/Level", "added", "()V", false);
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(1, 0);
			code.visitEnd();
		}));
	}

	@Test
	void whatOneModsMixinsAddIsThereForAnother() throws IOException {
		Path user = callerOfAdded();
		assertEquals(1, translate(user).get(0).verdict().broken().size());
		assertEquals(List.of(), translate(user, adder("added")).get(0).verdict().broken());
		List<Translator.Translated> again = translate(user, adder("added"));
		assertTrue(again.stream().allMatch(Translator.Translated::fromCache));
		// The other mod no longer adds it: what was fine isn't now, though the mod itself is the same.
		assertEquals(1, translate(user, adder("other")).get(0).verdict().broken().size());
	}

	/** A method that is final can't be overridden, unless a mixin of whichever mod puts one in its place that isn't. */
	@Test
	void aMethodThatOneModReplacesMayBeOverriddenByAnother() throws IOException {
		game.put("game/Level", type("game/Level", null, writer -> writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "close", "()V", null, null).visitEnd()));
		Path user = mod("user", null, TranslationFixture.type("user/Main", "game/Level", "Lapi/Mod;", writer -> close(writer)));
		assertEquals(1, translate(user).get(0).verdict().broken().size());
		byte[] overwriting = TranslationFixture.mixin("adder/Overwriting", List.of("game/Level"),
				writer -> close(writer).visitAnnotation("Lorg/spongepowered/asm/mixin/Overwrite;", true).visitEnd());
		assertEquals(List.of(), translate(user, adder(overwriting)).get(0).verdict().broken());
	}

	private static MethodVisitor close(ClassWriter writer) {
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "close", "()V", null, null);
		code.visitCode();
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 1);
		return code;
	}

	/** What the mixins add decides on the other mod's result, so two different lists must never look the same. */
	@Test
	void aLineBreakInANameHidesNoChange() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "second")));
		assertEquals(1, translate(user, fieldAdder("first:I\nsecond")).get(0).verdict().unproven().size());
		assertEquals(List.of(), translate(user, fieldAdder("first", "second")).get(0).verdict().unproven());
	}

	/** Here even their number is the same. */
	@Test
	void aLineBreakThatMovesFromOneNameToAnotherHidesNoChange() throws IOException {
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "first")));
		assertEquals(1, translate(user, fieldAdder("first:I\nsecond", "third")).get(0).verdict().unproven().size());
		assertEquals(List.of(), translate(user, fieldAdder("first", "second:I\nthird")).get(0).verdict().unproven());
	}

	/** An interface added to one class reads like the next class something is added to. */
	@Test
	void whatIsAddedToOneClassIsNotTakenForAnother() throws IOException {
		game.put("game/Other", type("game/Other", null, writer -> { }));
		Path user = mod("user", null, type("user/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Other", "second")));
		byte[] all = TranslationFixture.withInterfaces(adds("LevelMixin", "game/Level", "first", "second"), "game/Other");
		assertEquals(1, translate(user, adder(all)).get(0).verdict().unproven().size());
		assertEquals(List.of(), translate(user, adder(adds("LevelMixin", "game/Level", "first"), adds("OtherMixin", "game/Other", "second")))
				.get(0).verdict().unproven());
	}

	/** What could be read of it then is neither the old jar nor the new one. */
	@Test
	void nothingIsKeptOfAJarThatIsWrittenOverMeanwhile() throws IOException {
		Path jar = mod("good", null, type("good/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "open")));
		byte[] first = Files.readAllBytes(jar);
		byte[] second = first.clone();
		Arrays.fill(second, 30, second.length - 30, (byte) 0);
		AtomicBoolean written = new AtomicBoolean();
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		discovery.add(jar);
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(List.of(jar), pool);
			ClassBytesSource classes = name -> {
				if (name.equals("game/Level") && !written.getAndSet(true)) Files.write(jar, second);
				return game.get(name);
			};
			Translator translator = new Translator(TestPlatform.PLATFORM, SEAMS, cache, TestPlatform.parts(client));
			translator.translate(discovery.mods(), discovery.mods(), List.of(), open,
					new World(classes, ClassBytesSource.EMPTY, open, new ClassTweaks(), Map.of(), name -> false, name -> false), Set.of());
		}
		cache.finish(3);
		assertTrue(written.get());
		Files.write(jar, first);
		assertFalse(translate(jar).get(0).fromCache());
	}

	private Path fieldAdder(String... fields) throws IOException {
		return adder(adds("LevelMixin", "game/Level", fields));
	}

	private static byte[] adds(String mixin, String target, String... fields) {
		return TranslationFixture.mixin("adder/" + mixin, List.of(target), writer -> {
			for (String field : fields) writer.visitField(Opcodes.ACC_PUBLIC, field, "I", null, null).visitEnd();
		});
	}

	private Path adder(byte[]... mixins) throws IOException {
		TestJars jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("adder", "[[mixins]]\nconfig = \"adder.json\""));
		List<String> names = new ArrayList<>();
		for (byte[] mixin : mixins) {
			String name = new ClassReader(mixin).getClassName();
			jar.bytes(name + ".class", mixin);
			names.add('"' + name.substring("adder/".length()) + '"');
		}
		return jar.text("adder.json", "{\"package\": \"adder\", \"mixins\": " + names + "}").write(folder.resolve("adder.jar"));
	}

	/** What took so long may have been another jar, which isn't there any more. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 2 })
	void aModThatTookTooLongIsCheckedOnceMore(int again) throws IOException {
		Path slow = mod("slow", null, type("slow/Main", "Lapi/Mod;", writer -> uses(writer, "look", "game/Level", "open")));
		Path other = mod("other", null, type("other/Main", "Lapi/Mod;", writer -> { }));
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Translator translator = new Translator(TestPlatform.PLATFORM, SEAMS, cache, TestPlatform.parts(client),
				new Fence.Limits(Duration.ofMillis(300), Duration.ofSeconds(60), 1 << 20));
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		discovery.add(slow);
		discovery.add(other);
		List<ModJar> mods = discovery.mods();
		AtomicBoolean busy = new AtomicBoolean(true);
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(List.of(slow, other), pool);
			World world = new World(game::get, ClassBytesSource.EMPTY, open, new ClassTweaks(), Map.of(), name -> {
				while (busy.get() && name.equals("slow")) Fence.check();
				return false;
			}, name -> false);
			for (int look = 0; look < again; look++) {
				assertEquals(List.of(Fence.TOO_LONG), translator.translate(mods, mods, List.of(), open, world, Set.of()).get(0).verdict().broken());
			}
			busy.set(false);
			assertEquals(again == 1 ? List.of() : List.of(Fence.TOO_LONG),
					translator.translate(mods, mods, List.of(), open, world, Set.of()).get(0).verdict().broken());
		}
	}
}
