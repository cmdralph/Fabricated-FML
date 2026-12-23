package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Whole folders: a mod is only out for something that is there, or for something of its own, and the reason says so. */
class SettlingFoldersTest {
	private static final String CONFIG = "[[mixins]]\nconfig = \"shared.json\"\n";
	private static final String EMPTY = "{\"package\": \"some.mixin\", \"mixins\": []}";
	private static final int FOLDERS = 200;

	@TempDir
	Path temp;
	private final Map<String, byte[]> jars = new TreeMap<>();
	private final Map<String, TestJars> made = new HashMap<>();
	private TranslationCache cache;
	private Settling.Outcome outcome;
	private int looks;
	/** The files at the present look. */
	private List<String> there = List.of();
	private IntConsumer beforeLook = look -> { };
	private Consumer<String> beforeRead = type -> { };
	private Fence.Limits limits = Fence.Limits.DEFAULT;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(temp.resolve("game"), true, true);
	}

	private void add(String name, TestJars jar) throws IOException {
		jars.put(name, jar.toBytes());
		made.put(name, jar);
	}

	/** Settles some of the jars, found in this order, and returns the names of those of which something loads. */
	private List<String> settle(List<String> names) throws Exception {
		TranslationFixture fixture = new TranslationFixture();
		for (String type : List.of("game/First", "game/Last")) {
			fixture.game.put(type, TranslationFixture.type(type, null, writer -> writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd()));
		}
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		for (String name : names) {
			Path file = temp.resolve(name);
			if (!Files.exists(file)) Files.write(file, jars.get(name));
			discovery.add(file);
		}
		assertEquals(List.of(), discovery.refused());
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), Map.of("javafml", "3"));
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false), limits);
		looks = 0;
		try (JarPool pool = new JarPool()) {
			outcome = new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of()).settle(List.of(), (mods, checked, libraries, ids) -> {
				assertTrue(++looks < 1000, "it never ends");
				there = mods.stream().map(mod -> mod.candidate().source()).toList();
				beforeLook.accept(looks);
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				ClassBytesSource game = type -> {
					beforeRead.accept(type);
					return fixture.game.get(type);
				};
				World world = new World(game, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
		return outcome.resolution().loaded().stream().map(one -> one.source()).sorted().toList();
	}

	private List<String> nextLaunch() throws Exception {
		cache.finish(5);
		start();
		return settle();
	}

	private List<String> settle() throws Exception {
		return settle(List.copyOf(jars.keySet()));
	}

	private String reason(String source) {
		return outcome.resolution().disabled().stream().filter(one -> one.candidate().source().equals(source)).findFirst().orElseThrow().reason();
	}

	private static String needs(String owner, String id, String more) {
		return "[[dependencies." + owner + "]]\nmodId = \"" + id + "\"\n" + more + "\n";
	}

	private static String cantBeUsedWith(String owner, String id) {
		return needs(owner, id, "type = \"incompatible\"");
	}

	private static TestJars mod(String id, String version, String toml) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, toml).replace("\"1.0\"", "\"" + version + "\""));
	}

	private static TestJars broken(TestJars jar, String id) {
		return jar.bytes(id + "/Main.class", TranslationFixture.type(id + "/Main", "gone/Type", "Lapi/Mod;", writer -> { }));
	}

	/** Brings a version of the library "shared". */
	private static TestJars bringing(TestJars jar, String version, String range) throws IOException {
		return jar.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("shared", version, "lib.jar").replace("[1,)", range))
				.bytes("lib.jar", TestJars.create().text("version", version).toBytes());
	}

	@Test
	void anOlderCopyLoadsWhereTheNewerNeedsABrokenMod() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib.jar", broken(mod("lib", "1", ""), "lib"));
		assertEquals(List.of("app-1.jar"), settle());
		assertTrue(reason("app-2.jar").contains("needs lib, which is disabled: "), reason("app-2.jar"));
	}

	@Test
	void aNewerCopyIsUsedWithTheLibraryThatWorks() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib-1.jar", mod("lib", "1", needs("lib", "app", "type = \"incompatible\"\nversionRange = \"[1,2)\"")));
		add("lib-2.jar", mod("lib", "2", needs("lib", "gone", "")));
		assertEquals(List.of("app-2.jar", "lib-1.jar"), settle());
	}

	/** Neither of the newer copies can go first. */
	@Test
	void newerCopiesThatNeedOneAnotherAreDroppedTogether() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib-1.jar", mod("lib", "1", ""));
		add("lib-2.jar", mod("lib", "2", needs("lib", "app", "") + needs("lib", "gone", "")));
		assertEquals(List.of("app-2.jar", "lib-1.jar"), settle());
	}

	/** By Maven its version is newer than the newer of the two others, and older than the older one. */
	@Test
	void aJarThatCannotLoadDoesNotDecideWhichCopyIsNewer() throws Exception {
		add("evil.jar", mod("lib", "01.a.", needs("lib", "gone", "")));
		add("lib-1.jar", mod("lib", "1.0-beta", ""));
		add("lib-2.jar", mod("lib", "1.0", ""));
		add("user.jar", mod("user", "1", needs("user", "lib", "versionRange = \"[1.0,)\"")));
		assertEquals(List.of("lib-2.jar", "user.jar"), settle());
	}

	@Test
	void aBrokenModThatRulesOutAnotherIsNoReason() throws Exception {
		add("addon.jar", mod("addon", "1", needs("addon", "base", "")));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "evil")));
		add("evil.jar", broken(mod("evil", "1", cantBeUsedWith("evil", "addon")), "evil"));
		assertEquals(List.of("addon.jar", "base.jar"), settle());
	}

	/** The copy that is used lacks a method the third one calls. */
	@Test
	void aBrokenModsCopyOfAClassBreaksNoThirdMod() throws Exception {
		add("lib.jar", TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))));
		add("user.jar", TranslationFixture.mod("user", needs("user", "lib", ""), TranslationFixture.type("user/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V"))));
		add("evil.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("lib/Api", null, writer -> { })), "aaa"));
		assertEquals(List.of("lib.jar", "user.jar"), settle());
	}

	@Test
	void aLibraryVersionThatOnlyABrokenModWantsDecidesNothing() throws Exception {
		for (String evil : List.of("aaa.jar", "zzz.jar")) {
			jars.clear();
			add("good.jar", bringing(mod("good", "1", ""), "1", "[1,2)"));
			add("other.jar", bringing(mod("other", "1", ""), "3", "[1,)"));
			add(evil, bringing(broken(mod("evil", "1", ""), "evil"), "3", "[3,)"));
			assertEquals(List.of("good.jar", "other.jar"), settle(), evil);
		}
	}

	@Test
	void aConfigThatAppliesOnlyBesideABrokenModTakesNoName() throws Exception {
		add("aaa.jar", mod("aaa", "1", CONFIG + "requiredMods = [\"extra\"]\n").text("shared.json", EMPTY));
		add("good.jar", mod("good", "1", CONFIG).text("shared.json", EMPTY));
		add("extra.jar", mod("extra", "1", CONFIG).text("shared.json", EMPTY));
		assertEquals(List.of("aaa.jar", "good.jar"), settle());
		assertTrue(reason("extra.jar").contains("shared.json"), reason("extra.jar"));
	}

	@Test
	void reasonsAndWarningsAreAboutModsThatAreThere() throws Exception {
		add("good.jar", mod("good", "1", cantBeUsedWith("good", "aaa") + cantBeUsedWith("good", "there")));
		add("wary.jar", mod("wary", "1", needs("wary", "aaa", "type = \"discouraged\"")));
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa"));
		add("there.jar", mod("there", "1", ""));
		assertEquals(List.of("there.jar", "wary.jar"), settle());
		assertEquals("good can't be used with there 1", reason("good.jar"));
		assertEquals(List.of(), outcome.resolution().warnings());
	}

	@Test
	void aModInAJarThatGaveWayIsNotCalledMissing() throws Exception {
		add("user.jar", mod("user", "1", needs("user", "extra", "")));
		add("old.jar", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "") + "\n[[mods]]\nmodId = \"extra\"\n"));
		add("new.jar", mod("lib", "2", ""));
		assertEquals(List.of("new.jar"), settle());
		assertEquals("user needs extra, which is disabled: new.jar is used instead of old.jar", reason("user.jar"));
	}

	/** Each other's jar holds a copy of what the first asks for, but only these two have all they need. */
	@Test
	void modsThatNeedEachOtherAreTriedTogether() throws Exception {
		add("app-old.jar", mod("app", "1", needs("app", "absent", "")));
		add("app.jar", mod("app", "1", needs("app", "lib", "")));
		add("lib-two.jar", mod("lib", "1", needs("lib", "gone", "")));
		add("lib-one.jar", mod("lib", "1", needs("lib", "app", "")));
		assertEquals(List.of("app.jar", "lib-one.jar"), settle());
	}

	/** Either could take the place of the other for ever. */
	@Test
	void oneModInPlaceOfAnotherIsNoGain() throws Exception {
		add("app.jar", mod("app", "1", needs("app", "lib", "")));
		add("both.jar", mod("extra", "1", "[[mods]]\nmodId = \"lib\"\nversion = \"1\"\n"));
		add("extra.jar", mod("extra", "3", cantBeUsedWith("extra", "lib")));
		add("lib.jar", mod("lib", "1", ""));
		assertEquals(2, settle().size());
	}

	/** Only on the other side does the first need the second, which needs it and wants to load after it, as it does. */
	@Test
	void whatIsOnlyNeededOnTheOtherSideIsNotBroughtAlong() throws Exception {
		add("ui.jar", mod("ui", "1", needs("ui", "app", "side = \"CLIENT\"\nordering = \"AFTER\"")));
		add("app.jar", mod("app", "1", needs("app", "ui", "ordering = \"AFTER\"")));
		assertEquals(List.of("ui.jar"), settle());
	}

	/** Where only a few jars are looked at beside the rest, it isn't one of these that is at fault. */
	@Test
	void aJarThatIsReplacedMeanwhileIsNotThereAtAnyLook() throws Exception {
		for (int when = 1; when < 10; when++) {
			jars.clear();
			String at = when + "-";
			add(at + "aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("lib/Api", null, writer -> { })), "aaa"));
			add(at + "good.jar", mod("good", "1", ""));
			add(at + "lib.jar", TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
					TranslationFixture.type("lib/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V"))));
			int look = when;
			beforeLook = now -> {
				if (now == look) replace(at + "good.jar");
			};
			List<String> loaded = settle();
			if (looks < when) {
				assertTrue(when > 3, "it was never replaced after the first look");
				return;
			}
			assertEquals(List.of(at + "lib.jar"), loaded, "replaced before look " + when);
			assertTrue(reason(at + "good.jar").contains("changed while the game was starting"), reason(at + "good.jar"));
		}
	}

	/** The class it uses is the replaced jar's, which may lack what the new one has. */
	@Test
	void aJarThatIsReplacedMeanwhileIsNoFaultOfOthers() throws Exception {
		add("a.jar", TranslationFixture.mod("aaa", "", TranslationFixture.type("common/Api", null, writer -> { })));
		add("b.jar", TranslationFixture.mod("bbb", "", TranslationFixture.type("common/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type("bbb/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "common/Api", "hello()V"))));
		beforeLook = look -> {
			if (look == 1) replace("a.jar");
		};
		assertEquals(List.of("b.jar"), settle());
	}

	/** Its copies of the other's classes are what makes checking that one take so much. */
	@Test
	void aJarThatUsesUpAnothersRoomKeepsItOutOnlyWhileItIsThere() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		byte[][] own = new byte[10][];
		byte[][] copies = new byte[own.length][];
		for (int i = 0; i < own.length; i++) {
			String prefix = "gone/I" + i + "_";
			own[i] = TranslationFixture.type("good/C" + i, null, writer -> { });
			copies[i] = TranslationFixture.withInterfaces(own[i], IntStream.range(0, 1000).mapToObj(number -> prefix + number).toArray(String[]::new));
		}
		add("aaa.jar", TranslationFixture.mod("aaa", "", copies));
		add("good.jar", TranslationFixture.mod("good", "", own));
		assertEquals(List.of("good.jar"), settle());
	}

	/** While the class it is added to isn't there, the mixin adds nothing. */
	@Test
	void whatAModAddsToAnotherIsSeenAgainWhenThatOneIsBack() throws Exception {
		add("aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("core/Api", null, writer -> { })), "aaa"));
		add("core.jar", TranslationFixture.mod("core", "", TranslationFixture.type("core/Api", null, writer -> TranslationFixture.uses(writer, "own", "game/Level", "open")),
				TranslationFixture.type("core/Main", "Lapi/Mod;", writer -> {
					TranslationFixture.uses(writer, "look", "core/Api", "own()V");
					MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
					code.visitCode();
					code.visitInsn(Opcodes.ACONST_NULL);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "core/Api", "bonus", "()V", false);
					code.visitMethodInsn(Opcodes.INVOKESTATIC, "core/Api", "own", "()V", false);
					code.visitInsn(Opcodes.RETURN);
					code.visitMaxs(0, 0);
					code.visitEnd();
				})));
		add("ext.jar", TranslationFixture.mod("ext", "[[mixins]]\nconfig = \"ext.json\"", TranslationFixture.mixinAdding("ext/mixin/ApiMixin", "core/Api", "bonus"))
				.text("ext.json", "{\"package\": \"ext.mixin\", \"mixins\": [\"ApiMixin\"]}"));
		assertEquals(List.of("core.jar", "ext.jar"), settle());
	}

	/** While the interface isn't there, Mixin leaves the mixin out. */
	@Test
	void whatAMixinAddsIsSeenAgainWhenItsInterfaceIsBack() throws Exception {
		ClassWriter soft = new ClassWriter(0);
		soft.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "core/Soft", null, TranslationFixture.OBJECT, null);
		add("aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("core/Api", null, writer -> { })), "aaa"));
		add("core.jar", TranslationFixture.mod("core", "", TranslationFixture.type("core/Api", null, writer -> TranslationFixture.uses(writer, "own", "game/Level", "open")),
				soft.toByteArray(), TranslationFixture.type("core/Main", "Lapi/Mod;", writer -> {
					TranslationFixture.uses(writer, "<clinit>", "core/Api", "own()V");
					TranslationFixture.uses(writer, "<init>", "game/Level", "bonus()V");
				})));
		add("ext.jar", TranslationFixture.mod("ext", "[[mixins]]\nconfig = \"ext.json\"", TranslationFixture.mixin("ext/mixin/LevelMixin", List.of("game/Level"), writer -> {
			TranslationFixture.addImplements(writer, List.of("core/Soft"));
			TranslationFixture.uses(writer, "bonus", "game/Level", "open");
		})).text("ext.json", "{\"package\": \"ext.mixin\", \"mixins\": [\"LevelMixin\"]}"));
		assertEquals(List.of("core.jar", "ext.jar"), settle());
	}

	/** The bundled mod is quick, so what is known of it from the launch before is no reason to keep it. */
	@Test
	void aModThatTakesTooLongTakesItsWholeJarWithItAtEveryLaunch() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/Slow")) Fence.check();
		};
		add("aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("good/Api", null, writer -> { })), "aaa"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "good/Api", "hello()V"))));
		add("slow.jar", TranslationFixture.mod("slow", "", TranslationFixture.type("slow/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Slow", "open")))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar")).bytes("quick.jar", mod("quick", "1", "").toBytes()));
		assertEquals(List.of("good.jar"), settle());
		for (int launch = 2; launch < 5; launch++) {
			assertEquals(List.of("good.jar"), nextLaunch(), "launch " + launch);
			assertEquals(Fence.TOO_LONG, reason("slow.jar"));
			assertEquals(Fence.TOO_LONG, reason("slow.jar > quick.jar"));
		}
	}

	/** Its main mod is tried again beside each that comes back, and the bundled one is there meanwhile. */
	@Test
	void aModThatRunsOutIsNoFaultOfWhatIsTriedNext() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/Slow") && looks > 1) Fence.check();
		};
		TestJars copies = mod("aaa", "1", "");
		for (String id : List.of("slow", "yak", "zoo")) copies.bytes(id + "/Api.class", TranslationFixture.type(id + "/Api", null, writer -> { }));
		add("aaa.jar", broken(copies, "aaa"));
		add("slow.jar", using("slow", "game/Slow", "open", "slow/Api").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar"))
				.bytes("quick.jar", mod("quick", "1", "").toBytes()));
		add("yak.jar", using("yak", "zoo/Api", "hello()V", "yak/Api"));
		add("zoo.jar", using("zoo", "game/Level", "open", "zoo/Api"));
		assertEquals(List.of("slow.jar > quick.jar", "yak.jar", "zoo.jar"), settle());
		assertEquals(Fence.TOO_LONG, reason("slow.jar"));
		assertEquals(List.of("slow.jar > quick.jar", "yak.jar", "zoo.jar"), nextLaunch());
	}

	/** It was slow only beside the broken one, and is not to blame for what ends the first settling. */
	@ParameterizedTest
	@CsvSource({ "bbb.jar, true", "zzz.jar, true", "zzz.jar, false" })
	void aModThatWorksWithoutTheBrokenOneIsNotLostWithAnother(String other, boolean isSlow) throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && there.contains("aaa.jar") || type.equals("game/Last") && isSlow) Fence.check();
		};
		beforeLook = look -> {
			if (!isSlow && !there.contains("aaa.jar") && there.contains("good.jar") && there.contains(other)) replace(other);
		};
		// What it opens changes for the others too, so nothing known of them from beside it holds without it.
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		add(other, TranslationFixture.mod("other", "", TranslationFixture.type("other/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open"))));
		assertEquals(List.of("good.jar"), settle(), () -> reason("good.jar"));
		assertTrue(reason("aaa.jar").contains("gone/Type"), reason("aaa.jar"));
		assertTrue(reason(other).contains(isSlow ? Fence.TOO_LONG : "changed while"), reason(other));
	}

	/** The second broken one is only looked at once the jar it can't be used with is gone, and makes the same mod slow. */
	@Test
	void aModIsForgivenAnewWhenAllBeginsAgain() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && (there.contains("aaa.jar") || there.contains("bbb.jar"))) Fence.check();
		};
		beforeLook = look -> {
			if (!there.contains("aaa.jar") && there.contains("good.jar") && there.contains("zzz.jar")) replace("zzz.jar");
		};
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("bbb.jar", broken(mod("bbb", "1", cantBeUsedWith("bbb", "zzz")), "bbb").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		add("zzz.jar", mod("zzz", "1", ""));
		assertEquals(List.of("good.jar"), settle(), () -> reason("good.jar"));
	}

	/** The broken one rules out another mod, so all are tried together once more after good.jar has worked beside that one. */
	@Test
	void aModThatWorkedIsNotLostBesideABrokenOneThatIsTriedAgain() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && there.contains("aaa.jar")) Fence.check();
		};
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("bbb.jar", mod("bbb", "1", cantBeUsedWith("bbb", "aaa")));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		assertEquals(List.of("bbb.jar", "good.jar"), settle(), () -> reason("good.jar"));
	}

	/** Each would run out again beside every other that comes back. */
	@Test
	void manyThatRunOutCostFewLooks() throws Exception {
		limits = new Fence.Limits(Duration.ofMillis(300), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.startsWith("slow/")) Fence.check();
		};
		for (int i = 0; i < 10; i++) {
			String id = "slow" + i;
			add(id + ".jar", TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "slow/" + id, "open"))));
		}
		add("good.jar", mod("good", "1", ""));
		assertEquals(List.of("good.jar"), settle());
		assertTrue(looks < 10, looks + " looks");
	}

	/** A mod that needs its own copy of {@code api} and this member, and adds to the game. */
	private static TestJars using(String id, String owner, String member, String api) {
		return TranslationFixture.mod(id, "[[mixins]]\nconfig = \"" + id + ".json\"", TranslationFixture.mixinAdding(id + "/mixin/LevelMixin", "game/Level", id),
				TranslationFixture.type(api, null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type(id + "/Main", "Lapi/Mod;", writer -> {
					TranslationFixture.uses(writer, "<clinit>", api, "hello()V");
					TranslationFixture.uses(writer, "<init>", owner, member);
				})).text(id + ".json", "{\"package\": \"" + id + ".mixin\", \"mixins\": [\"LevelMixin\"]}");
	}

	/** What was read of it then must not be kept for the jar it was before, which may come back. */
	@Test
	void aJarWrittenOverWhileOthersAreCheckedLeavesNoTrace() throws Exception {
		add("core.jar", TranslationFixture.mod("core", "", TranslationFixture.type("core/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))));
		add("user.jar", TranslationFixture.mod("user", needs("user", "core", ""), TranslationFixture.type("user/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "core/Api", "hello()V"))));
		assertEquals(List.of("core.jar", "user.jar"), settle());
		add("zoo.jar", using("zoo", "game/Level", "open", "zoo/Api"));
		byte[] before = jars.get("core.jar");
		beforeRead = type -> write("core.jar", new byte[before.length]);
		assertEquals(List.of("zoo.jar"), nextLaunch());
		assertTrue(reason("core.jar").contains("changed while the game was starting"), reason("core.jar"));
		beforeRead = type -> { };
		write("core.jar", before);
		for (int launch = 3; launch < 5; launch++) assertEquals(List.of("core.jar", "user.jar", "zoo.jar"), nextLaunch(), "launch " + launch);
	}

	/** The bundled mod's own file is still there, but belongs to a jar that isn't. */
	@Test
	void aJarThatIsReplacedTakesAllItHoldsWithIt() throws Exception {
		add("evil.jar", broken(mod("evil", "1", ""), "evil"));
		add("host.jar", mod("host", "1", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar"))
				.bytes("quick.jar", mod("quick", "1", cantBeUsedWith("quick", "evil")).toBytes()));
		beforeLook = look -> {
			if (look == 1) replace("host.jar");
		};
		assertEquals(List.of(), settle());
		assertTrue(reason("host.jar > quick.jar").contains("changed while"), reason("host.jar > quick.jar"));
	}

	/** A hard link, as a backup program makes them, changes what the file system says of a file, and no byte of it. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 100 })
	void modsAreLookedAtAgainWhenAJarIsOnlyTouched(int times) throws Exception {
		add("good.jar", mod("good", "1", ""));
		add("other.jar", TranslationFixture.mod("other", "", TranslationFixture.type("other/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open"))));
		List<Path> links = new ArrayList<>();
		String before = TranslationCache.stamp(Files.write(temp.resolve("probe"), new byte[1]));
		Files.createLink(temp.resolve("probe2"), temp.resolve("probe"));
		assumeFalse(before.equals(TranslationCache.stamp(temp.resolve("probe"))), "the file system doesn't tell");
		beforeRead = type -> {
			if (!type.equals("game/Last") || links.size() == times) return;
			links.add(temp.resolve("link" + links.size()));
			try {
				Files.createLink(links.get(links.size() - 1), temp.resolve("good.jar"));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		};
		List<String> loaded = settle();
		if (times == 1) {
			assertEquals(List.of("good.jar", "other.jar"), loaded);
		} else {
			assertEquals(List.of("other.jar"), loaded);
			assertTrue(reason("good.jar").contains("changed while"), reason("good.jar"));
			assertTrue(looks < 10, looks + " looks");
		}
	}

	/** It is the same as before when all is done, but was not when it was read. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 100 })
	void aJarWrittenAnewWhileItIsCheckedLeavesNoTrace(int times) throws Exception {
		add("good.jar", TranslationFixture.mod("good", "[[mixins]]\nconfig = \"good.json\"", TranslationFixture.mixinAdding("good/mixin/LevelMixin", "game/Level", "good"),
				TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open")))
				.text("META-INF/accesstransformer.cfg", "public game.First open\n").text("good.json", "{\"package\": \"good.mixin\", \"mixins\": [\"LevelMixin\"]}"));
		byte[] before = jars.get("good.jar");
		byte[] damaged = before.clone();
		String text = new String(before, StandardCharsets.ISO_8859_1);
		int name = text.indexOf("good.json");
		while (!text.startsWith("PK\3\4", name - 30)) name = text.indexOf("good.json", name + 1);
		Arrays.fill(damaged, name + "good.json".length(), text.indexOf("PK", name), (byte) 0x55);
		List<String> reads = new ArrayList<>();
		beforeRead = type -> {
			if (Collections.frequency(reads, type) < times) {
				if (type.equals("game/First")) write("good.jar", damaged);
				if (type.equals("game/Last")) write("good.jar", before);
			}
			reads.add(type);
		};
		assertEquals(times == 1 ? List.of("good.jar") : List.of(), settle(), () -> reason("good.jar"));
		assertTrue(reads.indexOf("game/First") < reads.indexOf("game/Last"), reads.toString());
		beforeRead = type -> { };
		assertEquals(List.of("good.jar"), nextLaunch(), () -> reason("good.jar"));
	}

	/** The last look is at the newer copy, without the older one that is loaded in the end. */
	@Test
	void whatIsLoadedIsWhatWasChecked() throws Exception {
		for (int when = 1; when < 10; when++) {
			jars.clear();
			String at = when + "-";
			add(at + "lib-1.jar", mod("lib", "1", ""));
			add(at + "lib-2.jar", broken(mod("lib", "2", ""), "lib"));
			int look = when;
			beforeLook = now -> {
				if (now == look) replace(at + "lib-1.jar");
			};
			List<String> loaded = settle();
			if (looks < when) {
				assertTrue(when > 3, "it was never replaced after the first look");
				return;
			}
			assertEquals(List.of(), loaded, "replaced before look " + when);
		}
	}

	/** In place, as a program does that doesn't make a new file. */
	private void write(String name, byte[] content) {
		try {
			Files.write(temp.resolve(name), content);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private void replace(String name) {
		try {
			Path jar = temp.resolve(name);
			Files.delete(jar);
			Files.write(jar, made.get(name).text("new", "").toBytes());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** By Maven each of these versions is newer than the one before it, all around. */
	@ParameterizedTest
	@ValueSource(strings = { "1--rc 1 1ax26final", "1ax26final 1--rc 1 1ax26final", "1.x-26.3 1.0-beta 1.0 1.0", "1.a. 1.0-beta 1 1" })
	void versionsThatAreNewerInACircleComeToAnEnd(String versions) throws Exception {
		List<String> all = List.of(versions.split(" "));
		for (int i = 0; i < all.size(); i++) add(i + ".jar", mod("lib", all.get(i), ""));
		add("good.jar", mod("good", "1", ""));
		List<String> loaded = settle();
		assertEquals(2, loaded.size());
		assertTrue(loaded.contains("good.jar"));
		String warnings = String.join("\n", outcome.resolution().warnings());
		for (int i = 0; i < all.size(); i++) {
			assertTrue(loaded.contains(i + ".jar") || warnings.contains(i + ".jar (" + all.get(i) + ") is ignored"), i + ": " + warnings);
		}
	}

	/** Each brings its copy of the same mod. */
	@ParameterizedTest
	@ValueSource(strings = { "1.x-26.3 1.0-beta 1.0 1.0", "1.a. 1.0-beta 1 1" })
	void bundledVersionsThatAreNewerInACircleComeToAnEnd(String versions) throws Exception {
		List<String> all = List.of(versions.split(" "));
		for (int i = 0; i < all.size(); i++) {
			String id = "m" + i;
			add(id + ".jar", mod(id, "1", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle(id, "1", "lib.jar"))
					.bytes("lib.jar", mod("lib", all.get(i), "").toBytes()));
		}
		assertEquals(5, settle().size());
	}

	/** What it bundles would be used in its own place, but needs another version of a mod that is there. */
	@Test
	void aJarIsTriedWithoutTheCopyThatCostsMoreThanItBrings() throws Exception {
		add("with-lib.jar", mod("app", "1", "").bytes("new.jar", mod("lib", "3", "").toBytes())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("lib", "3", "new.jar")));
		add("lib.jar", mod("lib", "1", needs("lib", "tools", "")));
		add("tools.jar", mod("bit", "1", "[[mods]]\nmodId = \"tools\"\nversion = \"1\"\n")
				.bytes("bit.jar", mod("bit", "1", needs("bit", "lib", "type = \"optional\"\nversionRange = \"[1]\"")).toBytes())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("bit", "1", "bit.jar")));
		assertEquals(List.of("tools.jar", "with-lib.jar", "with-lib.jar > new.jar"), settle());
	}

	/** While that one was tried, its copy of a class was the one used. */
	@Test
	void whatIsWrongWithAModIsNotPutOnOneThatIsNotThere() throws Exception {
		add("a.jar", TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Main", "gone/Type", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "look", "lib/Tool", "own()V")),
				TranslationFixture.type("lib/Tool", null, writer -> TranslationFixture.uses(writer, "own", "game/Level", "open"))));
		add("b.jar", TranslationFixture.mod("aaa", needs("aaa", "lib", "ordering = \"BEFORE\""), TranslationFixture.type("lib/Tool", null, writer -> { })));
		add("good.jar", mod("good", "1", ""));
		assertEquals(List.of("good.jar"), settle());
		assertFalse(reason("a.jar").contains("b.jar"), reason("a.jar"));
	}

	/** Neither of its mods loads, but each has an id of an honest one. */
	@Test
	void aJarWithTheIdsOfOthersTakesNoneOut() throws Exception {
		TestJars inner = broken(mod("zzz", "1", "\n[[mods]]\nmodId = \"app\"\n"), "zzz");
		add("app.jar", mod("app", "1", needs("app", "lib", "")));
		add("lib.jar", mod("lib", "1", ""));
		add("evil.jar", mod("lib", "99", needs("lib", "absent", "")).bytes("inner.jar", inner.toBytes())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("inner", "1", "inner.jar")));
		assertEquals(List.of("app.jar", "lib.jar"), settle());
	}

	@Test
	void copiesOfABrokenModCostFewLooks() throws Exception {
		TestJars evil = mod("evil", "1", "");
		List<String> entries = new ArrayList<>();
		for (int i = 1; i <= 40; i++) {
			evil.bytes(i + ".jar", broken(mod("lib", String.valueOf(i), ""), "lib").toBytes());
			entries.add(TranslationFixture.bundle("a" + i, "1", i + ".jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("evil.jar", evil.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		add("good.jar", mod("good", "1", ""));
		assertEquals(List.of("good.jar"), settle());
		assertTrue(looks <= 2 * (Settling.PATIENCE + 2), looks + " looks");
	}

	/** Each only works without the next, and the last is broken. */
	@Test
	void manyJarsThatRuleOneAnotherOutCostFewLooksEach() throws Exception {
		int size = 30;
		for (int i = 0; i < size; i++) {
			String id = "m" + (10 + i);
			TestJars jar = mod(id, "1", i + 1 < size ? cantBeUsedWith(id, "m" + (11 + i)) : "");
			add(id + ".jar", i + 1 < size ? jar : broken(jar, id));
		}
		assertEquals(size / 2, settle().size());
		assertTrue(looks <= 5 * size, looks + " looks");
	}

	/** What loads works by itself, no jar that is out would load beside it, and the order in which they are found is no matter. */
	@Test
	void inAnyFolderNothingIsOutThatWouldFit() throws Exception {
		for (int seed = 0; seed < FOLDERS; seed++) {
			jars.clear();
			Random random = new Random(seed * 7919L);
			for (int i = 2 + random.nextInt(4); i > 0; i--) add("s" + seed + "-" + i + ".jar", random(random));
			String folder = "folder " + seed;
			List<String> names = new ArrayList<>(jars.keySet());
			List<String> loaded = settle(names);
			String told = told();
			Collections.shuffle(names, random);
			assertEquals(loaded, settle(names), folder);
			assertEquals(told, told(), folder);
			assertEquals(loaded, settle(loaded), folder);
			assertEquals("", told(), folder);
			for (String other : names) {
				if (loaded.contains(other)) continue;
				List<String> more = new ArrayList<>(loaded);
				more.add(other);
				assertTrue(settle(more).size() <= loaded.size(), folder + ": " + other + " fits beside " + loaded + ", but: " + told);
			}
		}
	}

	private String told() {
		return Stream.concat(outcome.resolution().disabled().stream().map(one -> one.candidate().source() + ": " + one.reason()), outcome.resolution().warnings().stream())
				.collect(Collectors.joining("\n"));
	}

	private static TestJars random(Random random) throws IOException {
		UnaryOperator<String> other = own -> {
			String id = "m" + random.nextInt(5);
			return id.equals(own) ? "m9" : id;
		};
		String id = "m" + random.nextInt(5);
		StringBuilder toml = new StringBuilder();
		boolean isBroken = random.nextInt(5) == 0;
		for (int i = random.nextInt(3); i > 0; i--) {
			String type = List.of("required", "optional", "incompatible").get(random.nextInt(3));
			String range = List.of("", "[2,)", "[1,2)").get(random.nextInt(3));
			String order = List.of("NONE", "NONE", "BEFORE", "AFTER").get(random.nextInt(4));
			toml.append(needs(id, other.apply(id), "type = \"" + type + "\"\nversionRange = \"" + range + "\"\nordering = \"" + order + "\""));
		}
		boolean hasConfig = random.nextInt(4) == 0;
		if (hasConfig) toml.append(CONFIG).append(random.nextInt(3) == 0 ? "requiredMods = [\"" + other.apply(id) + "\"]\n" : "");
		if (random.nextInt(6) == 0) toml.append("[[mods]]\nmodId = \"").append(other.apply(id)).append("\"\n");
		TestJars jar = mod(id, String.valueOf(1 + random.nextInt(2)), toml.toString());
		if (hasConfig) jar.text("shared.json", EMPTY);
		if (random.nextInt(4) == 0) bringing(jar, String.valueOf(1 + random.nextInt(3)), List.of("[1,)", "[1,3)", "[3,)").get(random.nextInt(3)));
		if (random.nextInt(4) == 0) {
			boolean isWhole = random.nextBoolean();
			jar.bytes("common/Api.class", TranslationFixture.type("common/Api", null, writer -> {
				if (isWhole) TranslationFixture.uses(writer, "hello", "game/Level", "open");
			}));
			jar.bytes(id + "/User.class", TranslationFixture.type(id + "/User", "Lapi/Mod;", writer -> {
				if (isWhole) TranslationFixture.uses(writer, "<clinit>", "common/Api", "hello()V");
			}));
		}
		return isBroken ? broken(jar, id) : jar;
	}
}
