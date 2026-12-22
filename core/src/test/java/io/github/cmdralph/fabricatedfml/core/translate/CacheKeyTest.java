package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.bundle;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixinAdding;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mod;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.uses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** A translation is reused only while everything it came from is the same. */
class CacheKeyTest {
	private static final KeyParts PARTS = TestPlatform.parts(false);

	@TempDir
	Path folder;
	private final TranslationFixture fixture = new TranslationFixture();
	/** What the neighbour and the user are built from. */
	private String neighbourAccess = "public game.Level open\n";
	private String neighbourAdds = "added";
	private String neighbourResource = "one";
	private String libraryText = "one";

	@BeforeEach
	void fabricMods() {
		fixture.fabric.put("other/Helper", type("other/Helper", null, writer -> uses(writer, "help", "game/Level", "open")));
		fixture.fabric.put("other/Unread", type("other/Unread", null, writer -> { }));
	}

	/** The mod under test: it reads a Fabric mod's class and bundles a library. */
	private Path user() throws IOException {
		byte[] library = TestJars.create().text("library", libraryText)
				.bytes("lib/Code.class", type("lib/Code", null, writer -> uses(writer, "run", "game/Level", "open"))).toBytes();
		return mod("user", "", type("user/Main", "Lapi/Mod;", writer -> uses(writer, "ask", "other/Helper", "help()V")))
				.text("META-INF/jarjar/metadata.json", bundle("code", "1.0", "code.jar")).bytes("code.jar", library)
				.write(folder.resolve("user.jar"));
	}

	private Path neighbour() throws IOException {
		return mod("neighbour", "[[mixins]]\nconfig = \"neighbour.json\"", mixinAdding("neighbour/LevelMixin", "game/Level", neighbourAdds))
				.text("neighbour.json", "{\"required\": true, \"package\": \"neighbour\", \"mixins\": [\"LevelMixin\"]}")
				.text("META-INF/accesstransformer.cfg", neighbourAccess).text("assets/neighbour/lang.json", neighbourResource)
				.write(folder.resolve("neighbour.jar"));
	}

	private boolean userCached(KeyParts parts, Path... more) throws IOException {
		List<Path> jars = Stream.concat(Stream.of(user(), neighbour()), Arrays.stream(more)).toList();
		return fixture.launch(folder.resolve("game"), parts, jars).get("user").fromCache();
	}

	@Test
	void aWarmCacheIsAHit() throws IOException {
		assertFalse(userCached(PARTS));
		assertTrue(userCached(PARTS));
	}

	static List<RecordComponent> components() {
		return List.of(KeyParts.class.getRecordComponents());
	}

	/** Every component there is, so that one added to the record and left out of the key fails here. */
	@ParameterizedTest
	@MethodSource("components")
	void anyOtherPartIsAMiss(RecordComponent changed) throws Exception {
		userCached(PARTS);
		assertFalse(userCached(with(changed)), changed.getName() + " is not in the key");
		assertTrue(userCached(with(changed)), "the same parts again");
	}

	private static KeyParts with(RecordComponent changed) throws ReflectiveOperationException {
		RecordComponent[] all = KeyParts.class.getRecordComponents();
		Class<?>[] types = new Class<?>[all.length];
		Object[] values = new Object[all.length];
		for (int i = 0; i < all.length; i++) {
			types[i] = all[i].getType();
			values[i] = all[i].getAccessor().invoke(PARTS);
			if (all[i].getName().equals(changed.getName())) values[i] = other(values[i]);
		}
		return KeyParts.class.getDeclaredConstructor(types).newInstance(values);
	}

	private static Object other(Object value) {
		if (value instanceof String text) return text + " changed";
		if (value instanceof Integer number) return number + 1;
		if (value instanceof Boolean flag) return !flag;
		return fail("say here how to change a " + value.getClass());
	}

	@Test
	void anotherJarIsAMiss() throws IOException {
		userCached(PARTS);
		libraryText = "two";
		assertFalse(userCached(PARTS));
	}

	@Test
	void anotherCopyOfItsLibraryIsAMiss() throws IOException {
		userCached(PARTS);
		Path newer = mod("newer", "").text("META-INF/jarjar/metadata.json", bundle("code", "2.0", "code.jar"))
				.bytes("code.jar", TestJars.create().text("library", "newer").toBytes()).write(folder.resolve("newer.jar"));
		assertFalse(userCached(PARTS, newer));
	}

	@Test
	void anotherModsAccessTransformerIsAMiss() throws IOException {
		userCached(PARTS);
		neighbourAccess = "public game.Level secret\n";
		assertFalse(userCached(PARTS));
	}

	@Test
	void whatAnotherModsMixinsAddIsAMiss() throws IOException {
		userCached(PARTS);
		neighbourAdds = "other";
		assertFalse(userCached(PARTS));
	}

	@Test
	void aChangedClassItReadIsAMiss() throws IOException {
		userCached(PARTS);
		fixture.fabric.put("other/Helper", type("other/Helper", null, writer -> { }));
		assertFalse(userCached(PARTS));
	}

	@Test
	void whatItDoesntDependOnIsAHit() throws IOException {
		userCached(PARTS);
		neighbourResource = "two";
		fixture.fabric.put("other/Unread", type("other/Unread", null, writer -> uses(writer, "new", "game/Level", "open")));
		assertTrue(userCached(PARTS));
	}

	/** Of a class two mods have, one copy is used for both: the first mod's, and a Fabric mod's before all. */
	@Test
	void anotherModsCopyOfItsOwnClassIsAMiss() throws IOException {
		Path user = mod("user", "", type("duck/Shared", null, writer -> uses(writer, "call", "game/Level", "open")),
				type("user/Main", "Lapi/Mod;", writer -> uses(writer, "ask", "duck/Shared", "call()V"))).write(folder.resolve("user.jar"));
		Path other = mod("other", "", type("duck/Shared", null, writer -> { })).write(folder.resolve("other.jar"));
		assertEquals(List.of(), problems(false, user));
		assertEquals(List.of(), problems(true, user));
		assertEquals(1, problems(false, other, user).size());
		assertEquals(1, problems(true, other, user).size());
		assertEquals(List.of(), problems(true, user), "alone again");
		fixture.fabric.put("duck/Shared", type("duck/Shared", null, writer -> uses(writer, "another", "game/Level", "open")));
		assertEquals(1, problems(false, user).size());
	}

	private List<String> problems(boolean cached, Path... jars) throws IOException {
		Translator.Translated user = fixture.launch(folder.resolve("game"), PARTS, List.of(jars)).get("user");
		assertEquals(cached, user.fromCache());
		return Stream.concat(user.verdict().broken().stream(), user.verdict().unproven().stream()).toList();
	}

	/** A disk that fails once must not leave a verdict that lasts. */
	@Test
	void nothingIsKeptOfALaunchThatCouldNotReadTheGame() throws IOException {
		Path user = user();
		fixture.unreadable = "game/Level";
		IOException failure = assertThrows(IOException.class, () -> problems(false, user));
		assertTrue(failure.getMessage().contains("game/Level"), failure.getMessage());
		fixture.unreadable = null;
		assertEquals(List.of(), problems(false, user));
	}
}
