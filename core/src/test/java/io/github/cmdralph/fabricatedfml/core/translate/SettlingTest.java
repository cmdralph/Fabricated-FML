package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
	private int rounds;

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
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), Map.of("javafml", "3"));
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false));
		return new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of()).settle(List.of(off), (mods, libraries, ids) -> {
			rounds++;
			try (OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList())) {
				World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, libraries, open, world, ids);
			}
		});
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
