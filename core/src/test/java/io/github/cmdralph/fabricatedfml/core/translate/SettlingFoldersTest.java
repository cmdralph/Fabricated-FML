package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Whole folders: a mod is only out for something that is there, or for something of its own, and the reason says so. */
class SettlingFoldersTest extends SettlingFolders {
	private static final String CONFIG = "[[mixins]]\nconfig = \"shared.json\"\n";
	private static final String EMPTY = "{\"package\": \"some.mixin\", \"mixins\": []}";
	private static final int FOLDERS = 200;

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

	private static byte[] type(String name, String superName) {
		return TranslationFixture.type(name, superName, "Lapi/Mod;", writer -> SettlingCase.constructor(writer, superName == null ? "java/lang/Object" : superName));
	}

	/** It uses a class of base without saying so, and was first looked at where base wasn't. */
	@Test
	void aModIsNotToldThatAClassIsMissingThatIsThere() throws Exception {
		add("addon.jar", mod("addon", "1", "").bytes("addon/Main.class", type("addon/Main", "base/Api")));
		add("base.jar", mod("base", "1", needs("base", "addon", "type = \"incompatible\"\nversionRange = \"(,2)\"")).bytes("base/Api.class", type("base/Api", null)));
		assertEquals(List.of("base.jar"), settle());
		assertEquals("base can't be used with addon 1", reason("addon.jar"));
	}

	/** Base was out at first, for a broken mod. */
	@Test
	void whoNeedsSuchAModIsNotToldItEither() throws Exception {
		add("addon.jar", mod("addon", "1", "").bytes("addon/Main.class", type("addon/Main", "base/Api")));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "map")).bytes("base/Api.class", type("base/Api", null)));
		add("map.jar", broken(mod("map", "1", ""), "map"));
		add("rival.jar", mod("rival", "1", cantBeUsedWith("rival", "addon") + cantBeUsedWith("rival", "map")));
		add("user.jar", mod("user", "1", needs("user", "addon", "")));
		assertEquals(List.of("base.jar", "rival.jar"), settle());
		assertEquals("rival can't be used with addon 1", reason("addon.jar"));
		assertEquals("user needs addon, which is disabled: rival can't be used with addon 1", reason("user.jar"));
	}

	/** What it brings was not there when it was looked at, as the two rule each other out. */
	@Test
	void aModIsNotToldThatAClassIsMissingThatItBrings() throws Exception {
		add("addon.jar", holding(mod("addon", "1", "").bytes("addon/Main.class", type("addon/Main", "api/Api")),
				mod("api", "1", cantBeUsedWith("api", "addon")).bytes("api/Api.class", type("api/Api", null))));
		add("rival.jar", mod("rival", "1", cantBeUsedWith("rival", "api")));
		assertEquals(List.of("rival.jar"), settle());
		assertFalse(reason("addon.jar").contains("api/Api"), reason("addon.jar"));
	}

	/** Beside the copy that is used, this one's classes would not be the ones looked at. */
	@Test
	void whatIsWrongWithACopyIsSeenWithoutTheOneThatIsUsed() throws Exception {
		add("lib-1.jar", mod("lib", "1", "").bytes("lib/Main.class", type("lib/Main", null)));
		add("lib-2.jar", holding(broken(mod("lib", "2", ""), "lib"),
				mod("part", "1", needs("part", "lib", "type = \"incompatible\"\nversionRange = \"[2,)\""))));
		assertEquals(List.of("lib-1.jar", "lib-2.jar > mod0.jar"), settle());
		assertTrue(reason("lib-2.jar").contains("gone/Type"), reason("lib-2.jar"));
	}

	/** The class is that of a mod that the part's parent needs, and that can't load. */
	@Test
	void norThatOfWhatItNeeds() throws Exception {
		add("api.jar", holding(mod("app", "1", needs("app", "lib", "")),
				mod("part", "1", needs("part", "app", "")).bytes("part/Main.class", type("part/Main", "lib/Api"))));
		add("base.jar", holding(mod("base", "1", needs("base", "part", "type = \"incompatible\"")),
				mod("lib", "1", needs("lib", "absent", "")).bytes("lib/Api.class", type("lib/Api", null))));
		add("app.jar", mod("app", "1", "").bytes("app/Main.class", type("app/Main", "gone/Type")));
		assertEquals(List.of("base.jar"), settle());
		assertEquals("base can't be used with part 1", reason("api.jar > mod0.jar"));
	}

	/** Such a copy lacks what another one of the mod it needs has. */
	@ParameterizedTest
	@ValueSource(strings = { "lib-1.jar", "lib-9.jar" })
	void norThatWhatACopyItCantUseLacks(String old) throws Exception {
		add(old, broken(mod("lib", "1", "").bytes("lib/Api.class", type("lib/Api", null)), "lib"));
		add("lib-2.jar", broken(mod("lib", "2", "").bytes("lib/Api.class",
				TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))), "lib"));
		add("addon.jar", mod("addon", "1", needs("addon", "lib", "versionRange = \"[2,)\"")).bytes("addon/Main.class",
				TranslationFixture.type("addon/Main", "base/Api", "Lapi/Mod;", writer -> {
					SettlingCase.constructor(writer, "base/Api");
					TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V");
				})));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "map")).bytes("base/Api.class", type("base/Api", null)));
		add("map.jar", broken(mod("map", "1", ""), "map"));
		add("rival.jar", mod("rival", "1", cantBeUsedWith("rival", "addon") + cantBeUsedWith("rival", "map")));
		assertEquals(List.of("base.jar", "rival.jar"), settle());
		assertEquals("rival can't be used with addon 1", reason("addon.jar"));
	}

	/** The version it needs is broken as well, and the one that loads has no such class. */
	@Test
	void norThatWhatAnUnfitCopyThatLoadsLacks() throws Exception {
		add("lib-1.jar", mod("lib", "1", "").bytes("lib/Api.class", type("lib/Api", null)));
		add("lib-2.jar", broken(mod("lib", "2", "").bytes("lib/Base.class", type("lib/Base", null)), "lib"));
		add("addon.jar", broken(mod("addon", "1", needs("addon", "lib", "versionRange = \"[2,)\"")), "addon").bytes("addon/More.class", type("addon/More", "lib/Base")));
		assertEquals(List.of("lib-1.jar"), settle());
		assertFalse(reason("addon.jar").contains("lib/Base"), reason("addon.jar"));
	}

	/** Each second look is as long as a first one, and may take all the time that a jar is given. */
	@Test
	void aJarIsLookedAtAgainAFewTimesOnly() throws Exception {
		TestJars[] parts = new TestJars[42];
		for (int i = 2; i < parts.length; i++) parts[i] = broken(mod("part" + i, "1", ""), "part" + i);
		parts[0] = mod("late", "1", cantBeUsedWith("late", "map") + IntStream.range(2, parts.length).mapToObj(i -> cantBeUsedWith("late", "part" + i))
				.collect(Collectors.joining()));
		parts[1] = broken(mod("map", "1", ""), "map");
		add("many.jar", holding(mod("many", "1", ""), parts));
		assertEquals(List.of("many.jar", "many.jar > mod0.jar"), settle());
		assertTrue(looks <= 12, looks + " looks");
		assertTrue(reason("many.jar > mod30.jar").contains("late can't be used with part30"), reason("many.jar > mod30.jar"));
	}

	@Test
	void eachBrokenModOfAJarIsToldWhatIsWrongWithIt() throws Exception {
		TestJars[] parts = new TestJars[7];
		for (int i = 0; i < parts.length; i++) parts[i] = mod("part" + i, "1", "").bytes("part" + i + "/Main.class", type("part" + i + "/Main", "gone/Type" + i));
		add("suite.jar", holding(mod("suite", "1", ""), parts));
		add("other.jar", mod("other", "1", cantBeUsedWith("other", "part6")));
		assertEquals(List.of("other.jar", "suite.jar"), settle());
		for (int i = 0; i < 6; i++) assertTrue(reason("suite.jar > mod" + i + ".jar").contains("gone/Type" + i), told());
		assertTrue(looks <= 10, looks + " looks");
		assertTrue(reason("suite.jar > mod5.jar").startsWith("it couldn't be loaded when it was tried beside other mods: "), told());
	}

	/** Each is broken, and would take the place of one that loads. */
	@Test
	void soIsEachThatIsNewerThanOneThatLoads() throws Exception {
		TestJars[] old = new TestJars[6];
		TestJars[] parts = new TestJars[6];
		for (int i = 0; i < parts.length; i++) {
			old[i] = mod("part" + i, "1", "");
			parts[i] = mod("part" + i, "2", "").bytes("part" + i + "/Main.class", type("part" + i + "/Main", "gone/Type" + i));
		}
		add("old.jar", holding(mod("old", "1", ""), old));
		add("suite.jar", holding(mod("suite", "1", ""), parts));
		add("rival.jar", mod("rival", "1", needs("rival", "part5", "type = \"incompatible\"\nversionRange = \"[2,)\"")));
		settle();
		for (int i = 0; i < 5; i++) assertTrue(reason("suite.jar > mod" + i + ".jar").contains("gone/Type" + i), told());
		assertEquals("rival can't be used with part5 2", reason("suite.jar > mod5.jar"));
	}

	/** Which was out only beside another mod of its jar. */
	@Test
	void norThatWhatIsThereIsMissing() throws Exception {
		TestJars[] parts = new TestJars[4];
		for (int i = 0; i < 3; i++) parts[i] = mod("part" + i, "1", "").bytes("part" + i + "/Main.class", type("part" + i + "/Main", "gone/Type" + i));
		parts[3] = mod("part3", "1", "").bytes("part3/Main.class", type("part3/Main", "base/Api"));
		add("suite.jar", holding(mod("suite", "1", ""), parts));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "part0")).bytes("base/Api.class", type("base/Api", null)));
		settle();
		assertTrue(reason("suite.jar > mod3.jar").contains("its jar also holds"), told());
		assertTrue(reason("suite.jar > mod3.jar").contains("suite.jar > mod0.jar"), told());
	}

	@Test
	void whatIsWrongWithOneCountsMoreThanWhatItCantBeUsedWith() throws Exception {
		TestJars[] parts = new TestJars[5];
		for (int i = 0; i < parts.length; i++) {
			parts[i] = mod("part" + i, "1", i == 3 ? cantBeUsedWith("part3", "part4") : "").bytes("part" + i + "/Main.class", type("part" + i + "/Main", "gone/Type" + i));
		}
		add("suite.jar", holding(mod("suite", "1", ""), parts));
		settle();
		for (int i = 0; i < parts.length; i++) assertTrue(reason("suite.jar > mod" + i + ".jar").contains("gone/Type" + i), told());
	}

	/** What the other one has under the same name isn't what this one uses. */
	@Test
	void norThatWhatAnotherOfItsJarHasLacks() throws Exception {
		byte[] whole = TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "two", "game/Level", "open"));
		add("suite.jar", holding(mod("suite", "1", ""),
				broken(mod("other", "1", cantBeUsedWith("other", "map")), "other").bytes("lib/Api.class", type("lib/Api", null)),
				mod("user", "1", needs("user", "lib", "")).bytes("user/Main.class", TranslationFixture.type("user/Main", "base/Api", "Lapi/Mod;", writer -> {
					SettlingCase.constructor(writer, "base/Api");
					TranslationFixture.uses(writer, "<clinit>", "lib/Api", "two()V");
				})),
				broken(mod("lib", "1", ""), "lib").bytes("lib/Api.class", whole)));
		add("map.jar", broken(mod("map", "1", ""), "map"));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "other") + cantBeUsedWith("base", "map")).bytes("base/Api.class", type("base/Api", null)));
		assertEquals(List.of("base.jar", "suite.jar"), settle());
		assertTrue(reason("suite.jar > mod1.jar").startsWith("user needs lib, which is disabled: "), told());
	}

	/** One of them can't be there beside a mod that loads, and it says nowhere that it uses a class of that one. */
	@Test
	void aModThatLacksOneOfWhatItBundlesIsToldOfAll() throws Exception {
		add("suite.jar", holding(mod("suite", "1", "").bytes("suite/Main.class", type("suite/Main", "base/Api")).bytes("suite/More.class", type("suite/More", "part/Api")),
				broken(mod("other", "1", ""), "other"), mod("part", "1", "").bytes("part/Api.class", type("part/Api", null))));
		add("base.jar", mod("base", "1", cantBeUsedWith("base", "map")).bytes("base/Api.class", type("base/Api", null)));
		add("map.jar", broken(mod("map", "1", ""), "map"));
		add("rival.jar", mod("rival", "1", cantBeUsedWith("rival", "part")));
		assertEquals(List.of("base.jar", "rival.jar"), settle());
		assertEquals("its jar also holds mods that can't be loaded: suite.jar > mod0.jar, suite.jar > mod1.jar", reason("suite.jar"));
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

	/** Each other's jar holds a copy of what the first asks for, but only these two have all they need. */
	@Test
	void modsThatNeedEachOtherAreTriedTogether() throws Exception {
		add("app-old.jar", mod("app", "1", needs("app", "absent", "")));
		add("app.jar", mod("app", "1", needs("app", "lib", "")));
		add("lib-two.jar", mod("lib", "1", needs("lib", "gone", "")));
		add("lib-one.jar", mod("lib", "1", needs("lib", "app", "")));
		assertEquals(List.of("app.jar", "lib-one.jar"), settle());
	}

	/** Only on the other side does the first need the second, which needs it and wants to load after it, as it does. */
	@Test
	void whatIsOnlyNeededOnTheOtherSideIsNotBroughtAlong() throws Exception {
		add("ui.jar", mod("ui", "1", needs("ui", "app", "side = \"CLIENT\"\nordering = \"AFTER\"")));
		add("app.jar", mod("app", "1", needs("app", "ui", "ordering = \"AFTER\"")));
		assertEquals(List.of("ui.jar"), settle());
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
}
