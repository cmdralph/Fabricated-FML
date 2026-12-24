package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Mods that add constants to enums, from their jars to what is loaded. */
class EnumModTest {
	private static final String API = "io/github/cmdralph/fabricatedfml/core/enums/stub/";
	/** An enum that a mod of these tests can ship: the sample of the extender's tests. */
	private static final String COLOUR = "io/github/cmdralph/fabricatedfml/core/enums/sample/Colour";
	private static final String FILE = "META-INF/enums.json";

	private final TranslationFixture fixture = new TranslationFixture();
	@TempDir
	Path folder;
	private TranslationCache cache;
	private Discovery discovery;
	private Seams seams = TranslationFixture.seams();

	@BeforeEach
	void start() throws IOException {
		fixture.enums = new EnumTable(API, Map.of("game/Kind", new EnumInfo(Set.of("FIRST"), Set.of("(Ljava/lang/String;I)V"),
				Set.of("(Ljava/lang/String;II)V"), -1, -1, null, EnumPatch.NONE)));
		fresh();
	}

	private void fresh() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
	}

	/** A mod that adds these, each written {@code enum name constructor parameters}, the last may be left out if there are none. */
	private static TestJars adding(String id, String... entries) {
		String list = Stream.of(entries).map(entry -> entry.split(" ")).map(parts -> "{\"enum\": \"" + parts[0] + "\", \"name\": \"" + parts[1]
				+ "\", \"constructor\": \"" + parts[2] + "\", \"parameters\": " + (parts.length > 3 ? parts[3] : "[]") + "}").collect(Collectors.joining(", "));
		return withFile(id, "{\"entries\": [" + list + "]}");
	}

	private static TestJars withFile(String id, String file) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, "") + "enumExtensions = \"" + FILE + "\"\n").text(FILE, file);
	}

	private void add(String name, TestJars jar) throws IOException {
		discovery.add(Files.write(folder.resolve(name + ".jar"), jar.toBytes()));
		assertEquals(List.of(), discovery.refused());
	}

	private Settling.Outcome settle() throws Exception {
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), Map.of("javafml", "3"));
		Translator translator = new Translator(TestPlatform.PLATFORM, seams, fixture.enums, fixture.calls, cache, TestPlatform.parts(false));
		try (JarPool pool = new JarPool()) {
			return new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of(), fixture.enums).settle(List.of(), (mods, checked, libraries, ids) -> {
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
	}

	private static List<String> loaded(Settling.Outcome outcome) {
		return outcome.resolution().loaded().stream().map(one -> one.file().first().id()).sorted().toList();
	}

	private static Map<String, String> disabled(Settling.Outcome outcome) {
		return outcome.resolution().disabled().stream().collect(Collectors.toMap(one -> one.candidate().file().first().id(), Rejection::reason));
	}

	@Test
	void loadsAModAndKeepsWhatItAdds() throws Exception {
		add("alpha", adding("alpha", "game/Kind ALPHA_A ()V"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("alpha"), loaded(outcome));
		assertEquals(List.of(new EnumEntry("alpha", "game/Kind", "ALPHA_A", "()V", new EnumEntry.Values(List.of()))),
				discovery.enumEntries(outcome.mods().get(0).mod().candidate()));
	}

	@Test
	void asksForTheSeamsThatReadWhatAnEnumGainedForAModThatAddsConstantsToIt() throws Exception {
		seams = Seams.parse("{\"seams\": [{\"id\": \"kinds\", \"triggers\": [\"enum:game/Kind\"]}]}");
		add("alpha", adding("alpha", "game/Kind ALPHA_A ()V"));

		assertEquals(Set.of("enum:game/Kind"), settle().mods().get(0).verdict().triggers());
	}

	@Test
	void leavesOutAModWhoseFileThePlatformWouldNotTake() throws Exception {
		add("missing", withFile("missing", "{}").text("other.json", ""));
		add("gone", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("gone", "") + "enumExtensions = \"none.json\"\n"));
		add("unprefixed", adding("unprefixed", "game/Kind OTHER_A ()V"));
		add("outside", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("outside", "") + "enumExtensions = \"../e.json\"\n"));
		assertEquals(List.of(), discovery.mods().stream().filter(mod -> !discovery.unsupported().containsKey(mod.candidate())).toList());
		Map<String, String> reasons = discovery.unsupported().entrySet().stream()
				.collect(Collectors.toMap(one -> one.getKey().file().first().id(), Map.Entry::getValue));
		assertTrue(reasons.get("missing").startsWith("Failed to load enum extension data at " + FILE + " in mod missing"), reasons.get("missing"));
		assertEquals("Enum extender file none.json, provided by mod gone, does not exist", reasons.get("gone"));
		assertEquals("Enum extender file ../e.json, provided by mod outside, does not exist", reasons.get("outside"));
		assertTrue(reasons.get("unprefixed").contains("must be prefixed with the mod ID"), reasons.get("unprefixed"));
		// Too large to read costs its own jar only, like any other file that is.
		discovery.add(Files.write(folder.resolve("huge.jar"), withFile("huge", " ".repeat(300_000)).toBytes()));
		assertEquals(List.of("huge.jar"), discovery.refused().stream().map(Discovery.Refused::file).toList());
	}

	@Test
	void leavesOutAModWhoseConstantsTheEnumCannotTake() throws Exception {
		add("alpha", adding("alpha", "game/Kind ALPHA_A ()V"));
		add("odd", adding("odd", "game/Kind ODD_A (J)V [1]"));
		add("newer", adding("newer", "game/Kind NEWER_A (I)V [1]"));
		add("plain", adding("plain", "game/Level PLAIN_A ()V"));
		add("source", withFile("source", "{\"entries\": [{\"enum\": \"game/Kind\", \"name\": \"SOURCE_A\", \"constructor\": \"()V\", "
				+ "\"parameters\": {\"class\": \"source/Params\", \"field\": \"A\"}}]}"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("alpha"), loaded(outcome));
		Map<String, String> reasons = disabled(outcome);
		assertTrue(reasons.get("odd").contains("disallowed constructor '(J)V'"), reasons.get("odd"));
		assertTrue(reasons.get("newer").contains("Fabricated-FML doesn't add yet"), reasons.get("newer"));
		assertTrue(reasons.get("plain").contains("Tried to extend non-enum class or non-extensible enum: game.Level"), reasons.get("plain"));
		assertTrue(reasons.get("source").contains("there is no such class"), reasons.get("source"));
	}

	@Test
	void givesOneNameToTheModWithTheLongestIdThatFitsIt() throws Exception {
		add("a", adding("abc", "game/Kind ABC_X ()V"));
		add("b", adding("ab", "game/Kind ABC_X ()V"));
		add("c", adding("other", "game/Kind OTHER_X ()V"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("abc", "other"), loaded(outcome));
		assertEquals(Map.of("ab", "Found duplicate field ABC_X for enum game/Kind, provided by mods ab and abc; abc keeps it, as its id fits the name best"),
				disabled(outcome));
	}

	/** A mod that requires another and adds a constant of a name that both ids begin. */
	private static TestJars requiring(String id, String needed, String... entries) {
		return adding(id, entries).text(TestPlatform.METADATA,
				TestPlatform.toml(id, SettlingFolders.needs(id, needed, "")) + "enumExtensions = \"" + FILE + "\"\n");
	}

	@Test
	void leavesTheNameToTheModThatTheOtherCannotBeThereWithout() throws Exception {
		add("a", adding("create", "game/Kind CREATE_FOO_X ()V"));
		add("b", requiring("create_foo", "create", "game/Kind CREATE_FOO_X ()V"));
		add("c", requiring("addon", "create", "game/Kind ADDON_X ()V"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("addon", "create"), loaded(outcome));
		assertEquals(Map.of("create_foo", "Found duplicate field CREATE_FOO_X for enum game/Kind, provided by mods create and create_foo; "
				+ "create keeps it, as create_foo can't be there without it"), disabled(outcome));
	}

	@Test
	void countsNothingForAnEnumThatNobodyHas() throws Exception {
		add("a", adding("abc", "other/Missing ABC_X ()V"));
		add("b", adding("ab", "other/Missing ABC_X ()V"));
		assertEquals(List.of("ab", "abc"), loaded(settle()));
	}

	@Test
	void givesOneNameOfAnEnumThatAModBringsToOne() throws Exception {
		String entry = COLOUR + " ABC_X (Ljava/lang/String;I)V [\"a\",1]";
		add("a", adding("abc", entry));
		add("b", adding("ab", entry));
		add("owner", TranslationFixture.mod("owner", "").bytes(COLOUR + ".class", colour(true)));
		assertEquals(List.of("abc", "owner"), loaded(settle()));
	}

	@Test
	void givesOneNameOfAnEnumThatABundledLibraryBringsToOne() throws Exception {
		String entry = COLOUR + " ABC_X (Ljava/lang/String;I)V [\"a\",1]";
		add("a", adding("abc", entry));
		add("b", adding("ab", entry));
		add("owner", TranslationFixture.mod("owner", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("colours", "1.0", "colours.jar"))
				.bytes("colours.jar", TestJars.create().bytes(COLOUR + ".class", colour(true)).toBytes()));
		assertEquals(List.of("abc", "owner"), loaded(settle()));
	}

	/** What is left of a broken mod's jar would have the name first. */
	@Test
	void aModThatIsOnlyLeftOfAnotherKeepsNoNameFromOne() throws Exception {
		add("whole", SettlingFolders.holding(SettlingFolders.broken(TranslationFixture.mod("whole", ""), "whole"), adding("deep_sea", "game/Kind DEEP_SEA_FISH ()V")));
		add("deep", adding("deep", "game/Kind DEEP_SEA_FISH ()V"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("deep"), loaded(outcome));
		assertEquals("the mod of whole.jar, which brings it, isn't loaded, and no mod that is loaded needs it", disabled(outcome).get("deep_sea"));
	}

	@Test
	void leavesOutAJarWhoseModsAddOneName() throws Exception {
		add("pair", SettlingFolders.holding(adding("one", "game/Kind ONETWO_A ()V"), adding("onetwo", "game/Kind ONETWO_A ()V")));
		add("other", adding("other", "game/Kind OTHER_A ()V"));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("other"), loaded(outcome));
		assertTrue(disabled(outcome).get("one").contains("provided by mods one and onetwo"), disabled(outcome).get("one"));
	}

	private static byte[] colour(boolean withNumberConstructor) throws IOException {
		byte[] data;
		try (InputStream in = EnumModTest.class.getResourceAsStream("/" + COLOUR + ".class")) {
			data = in.readAllBytes();
		}
		if (withNumberConstructor) return data;
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		node.methods.removeIf(method -> method.name.equals("<init>") && method.desc.startsWith("(Ljava/lang/String;IZ"));
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	@Test
	void looksAgainWhenTheEnumOfAnotherModChanges() throws Exception {
		String flags = "(ZCBSIJFDLjava/lang/String;Ljava/lang/Object;)V";
		TestJars user = withFile("user", "{\"entries\": [{\"enum\": \"" + COLOUR + "\", \"name\": \"USER_A\", \"constructor\": \"" + flags
				+ "\", \"parameters\": [true, \"a\", 1, 2, 3, 4, 5, 6, \"b\", null]}]}");
		add("user", user);
		add("owner", TranslationFixture.mod("owner", "").bytes(COLOUR + ".class", colour(true)));
		assertEquals(List.of("owner", "user"), loaded(settle()));

		// The user's jar is as it was: only what it read of the other says that its result no longer holds.
		fresh();
		add("user", user);
		add("owner", TranslationFixture.mod("owner", "").bytes(COLOUR + ".class", colour(false)));
		Settling.Outcome outcome = settle();
		assertEquals(List.of("owner"), loaded(outcome));
		assertTrue(disabled(outcome).get("user").contains("disallowed constructor"), disabled(outcome).get("user"));
	}
}
