package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
	private TranslationCache cache;
	private Settling.Outcome outcome;
	private int looks;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(temp.resolve("game"), true, true);
	}

	private void add(String name, TestJars jar) throws IOException {
		jars.put(name, jar.toBytes());
	}

	/** Settles some of the jars, found in this order, and returns the names of those of which something loads. */
	private List<String> settle(List<String> names) throws Exception {
		TranslationFixture fixture = new TranslationFixture();
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		for (String name : names) {
			Path file = temp.resolve(name);
			if (!Files.exists(file)) Files.write(file, jars.get(name));
			discovery.add(file);
		}
		assertEquals(List.of(), discovery.refused());
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), Map.of("javafml", "3"));
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false));
		looks = 0;
		try (JarPool pool = new JarPool()) {
			outcome = new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of()).settle(List.of(), (mods, checked, libraries, ids) -> {
				assertTrue(++looks < 1000, "it never ends");
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
		return outcome.resolution().loaded().stream().map(one -> one.source()).sorted().toList();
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
		add("lib-old.jar", mod("lib", "1", needs("lib", "gone", "")));
		add("lib.jar", mod("lib", "1", needs("lib", "app", "")));
		assertEquals(List.of("app.jar", "lib.jar"), settle());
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
		add("a.jar", broken(TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Tool", null, writer -> { })), "lib"));
		add("b.jar", TranslationFixture.mod("aaa", needs("aaa", "lib", ""), TranslationFixture.type("lib/Tool", null,
				writer -> TranslationFixture.uses(writer, "own", "game/Level", "open"))));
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
