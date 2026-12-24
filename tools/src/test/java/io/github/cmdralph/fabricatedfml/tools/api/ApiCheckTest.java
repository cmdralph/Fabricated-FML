package io.github.cmdralph.fabricatedfml.tools.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

class ApiCheckTest {
	private static final String LEVEL = "net/minecraft/world/Level";
	private static final String ENTITY = "net/minecraft/world/Entity";
	private static final String HOLDER = "net/neoforged/neoforge/Holder";
	private static final String API = "net/neoforged/neoforge/Api";

	@TempDir
	Path dir;

	private Path game;
	private Path api;
	private Path platform;
	private Path libraries;

	@BeforeEach
	void inputs() throws IOException {
		game = new Jar()
				.add(Jar.type(LEVEL).field(Opcodes.ACC_PRIVATE, "seed", "J"))
				.add(Jar.type(ENTITY))
				.write(dir.resolve("game.jar"));
		api = new Jar()
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use", "(L" + LEVEL + ";L" + ENTITY + ";)V", code -> {
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getData", "()V", false);
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitFieldInsn(Opcodes.GETFIELD, LEVEL, "seed", "J");
					code.visitInsn(Opcodes.POP2);
					code.visitVarInsn(Opcodes.ALOAD, 1);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY, "attach", "()V", false);
					code.visitTypeInsn(Opcodes.NEW, "net/minecraft/world/Added");
					code.visitInsn(Opcodes.POP);
				}))
				.add(Jar.type(HOLDER).method(Opcodes.ACC_PUBLIC, "attach", "()V"))
				.add(Jar.type("net/neoforged/neoforge/LevelMixin").mixin().code(Opcodes.ACC_PUBLIC, "broken", "()V",
						code -> code.visitTypeInsn(Opcodes.CHECKCAST, "net/minecraft/Nowhere")))
				.write(dir.resolve("api.jar"));
		platform = new Jar().add(Jar.type("net/neoforged/fml/Loader")).write(dir.resolve("platform.jar"));
		libraries = dir.resolve("libraries");
		new Jar().add(Jar.type("com/google/Library")).write(libraries.resolve("com/google/library.jar"));
	}

	private String[] arguments(String out, String... more) {
		List<String> arguments = new ArrayList<>(List.of("neoforge", "--game", game.toString(), "--libraries", libraries.toString(),
				"--api", api.toString(), "--platform", platform.toString(), "--out", dir.resolve(out).toString()));
		arguments.addAll(Arrays.asList(more));
		return arguments.toArray(String[]::new);
	}

	private Map<String, Object> check(String... more) throws Exception {
		ApiCheck.run(new PrintStream(OutputStream.nullOutputStream()), arguments("out.json", more));
		return read(dir.resolve("out.json"));
	}

	static Map<String, Object> read(Path file) throws IOException, JsonException {
		return Json.parseObject(Files.readString(file));
	}

	/** Each reference as {@code KIND target owner member uses}. */
	static List<String> references(Map<String, Object> report) {
		return ((List<?>) report.get("references")).stream().map(each -> {
			Map<?, ?> entry = (Map<?, ?>) each;
			return entry.get("kind") + " " + entry.get("target") + " " + entry.get("owner") + " " + entry.get("member") + " " + entry.get("uses");
		}).toList();
	}

	static int number(Map<String, Object> report, String... path) {
		Object value = report;
		for (String key : path) value = ((Map<?, ?>) value).get(key);
		return ((Number) value).intValue();
	}

	private static final String MISSING_DATA = "MISSING_METHOD game " + LEVEL + " getData()V 1";
	private static final String PRIVATE_SEED = "NOT_ACCESSIBLE game " + LEVEL + " seed:J 1";
	private static final String MISSING_ATTACH = "MISSING_METHOD game " + ENTITY + " attach()V 1";
	private static final String MISSING_CLASS = "MISSING_CLASS game net/minecraft/world/Added null 1";

	@Test
	void reportsTheRawGapAndSkipsMixins() throws Exception {
		Map<String, Object> report = check();
		assertEquals(List.of(MISSING_CLASS, MISSING_ATTACH, MISSING_DATA, PRIVATE_SEED).stream().sorted().toList(),
				references(report).stream().sorted().toList());
		assertEquals(2, number(report, "classesChecked"));
		assertEquals(1, number(report, "classesSkipped"));
		assertEquals(4, number(report, "totals", "references"));
		assertEquals(1, number(report, "totals", "missingClasses"));
		assertEquals(2, number(report, "totals", "missingMembers"));
		assertEquals(4, number(report, "totals", "byTarget", "game", "references"));
		assertEquals(1, number(report, "totals", "byCause", "notAccessible"));
		Map<?, ?> missing = (Map<?, ?>) ((List<?>) ((Map<?, ?>) report.get("causes")).get("missingClass")).get(0);
		assertEquals("net/minecraft/world", missing.get("package"));
		Map<?, ?> first = (Map<?, ?>) ((List<?>) report.get("references")).get(0);
		assertEquals(API + ".use(L" + LEVEL + ";L" + ENTITY + ";)V", first.get("example"));
	}

	@Test
	void additionsCloseAGap() throws Exception {
		Path additions = Files.writeString(dir.resolve("additions.json"), "{\"" + LEVEL + "\": [\"getData()V\"]}");
		List<String> found = references(check("--additions", additions.toString()));
		assertTrue(!found.contains(MISSING_DATA) && found.contains(PRIVATE_SEED) && found.contains(MISSING_ATTACH), found.toString());
	}

	@Test
	void recipesInTheJarCloseAGap() throws Exception {
		ClassNode level = new ClassNode();
		level.name = LEVEL;
		MethodNode added = new MethodNode(Opcodes.ACC_PUBLIC, "getData", "()V", null, null);
		added.instructions.add(new InsnNode(Opcodes.RETURN));
		added.maxLocals = 1;
		new Jar().file(ClassRecipes.MEMBERS + LEVEL + ClassRecipes.SUFFIX, ClassRecipes.write(level, List.of(added), List.of()))
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use", "(L" + LEVEL + ";)V", code -> {
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getData", "()V", false);
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LEVEL, "getMore", "()V", false);
				})).write(api);
		assertEquals(List.of("MISSING_METHOD game " + LEVEL + " getMore()V 1"), references(check()));
	}

	@Test
	void tweaksCloseAGap() throws Exception {
		Path tweaks = Files.writeString(dir.resolve("api.classtweaker"),
				"classTweaker\tv1\tnamed\naccessible\tfield\t" + LEVEL + "\tseed\tJ\n");
		List<String> found = references(check("--tweaks", tweaks.toString()));
		assertTrue(!found.contains(PRIVATE_SEED) && found.contains(MISSING_DATA), found.toString());
	}

	@Test
	void shapesCloseAGap() throws Exception {
		Path shapes = Files.writeString(dir.resolve("shapes.json"), "{\"superclasses\": {\"" + ENTITY + "\": \"" + HOLDER + "\"}}");
		List<String> found = references(check("--shapes", shapes.toString()));
		assertTrue(!found.contains(MISSING_ATTACH) && found.contains(MISSING_DATA), found.toString());
	}

	@Test
	void leavesOutACopyOfTheGameAmongTheLibraries() throws Exception {
		new Jar().add(Jar.type(LEVEL).method(Opcodes.ACC_PUBLIC, "getData", "()V").field(Opcodes.ACC_PUBLIC, "seed", "J"))
				.add(Jar.type("net/minecraft/world/Added"))
				.write(libraries.resolve("net/neoforged/patched.jar"));
		Map<String, Object> report = check();
		assertEquals(4, references(report).size());
		assertEquals(List.of("patched.jar"), report.get("librariesLeftOut"));
	}

	@Test
	void seesThePlatformsLibrariesAndNestedJars() throws Exception {
		byte[] nested = new Jar().add(Jar.type("net/neoforged/nested/Inner")).bytes();
		api = new Jar()
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC, "use", "()V", code -> {
					for (String name : List.of("net/neoforged/nested/Inner", "com/google/Library", "net/neoforged/fml/Loader",
							"net/neoforged/fml/Gone", "org/absent/Library")) {
						code.visitInsn(Opcodes.ACONST_NULL);
						code.visitTypeInsn(Opcodes.CHECKCAST, name);
						code.visitInsn(Opcodes.POP);
					}
				}))
				.file("META-INF/jarjar/nested.jar", nested)
				.write(dir.resolve("api.jar"));
		assertEquals(List.of("MISSING_CLASS platform net/neoforged/fml/Gone null 1", "MISSING_CLASS libraries org/absent/Library null 1"),
				references(check()));
	}

	@Test
	void aLibraryCountsBeforeABundledCopyAndARootGivenFirstBeforeALaterOne() throws Exception {
		api = new Jar()
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC, "use", "()V",
						code -> code.visitMethodInsn(Opcodes.INVOKESTATIC, "com/google/Library", "find", "()V", false)))
				.write(dir.resolve("api.jar"));
		// The stripped copy sorts first by path, but it is a bundle.
		new Jar().add(Jar.type("com/google/Library")).write(libraries.resolve("a/tool-1-fatjar.jar"));
		Path real = new Jar().add(Jar.type("com/google/Library").method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "find", "()V"))
				.write(libraries.resolve("com/google/library.jar"));
		assertEquals(List.of(), references(check()));

		new Jar().add(Jar.type("com/google/Library")).write(libraries.resolve("b/old.jar"));
		assertEquals(List.of("MISSING_METHOD libraries com/google/Library find()V 1"), references(check()));
		libraries = Path.of(real + "," + libraries);
		assertEquals(List.of(), references(check()));
	}

	@Test
	void aMemberThatAPlatformClassInheritsFromTheGameIsTheGamesGap() throws Exception {
		api = new Jar()
				.add(Jar.type("net/neoforged/neoforge/Mob", ENTITY).code(Opcodes.ACC_PUBLIC, "use", "()V", code -> {
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/neoforged/neoforge/Mob", "getData", "()V", false);
					code.visitVarInsn(Opcodes.ALOAD, 0);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/neoforged/neoforge/Mob", "getData", "()V", false);
				}))
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC, "use", "()V", code -> {
					code.visitInsn(Opcodes.ACONST_NULL);
					code.visitMethodInsn(Opcodes.INVOKESTATIC, "net/neoforged/fml/Loader", "gone", "()V", false);
				}))
				.write(dir.resolve("api.jar"));
		assertEquals(List.of("MISSING_METHOD platform net/neoforged/fml/Loader gone()V 1",
				"MISSING_METHOD game net/neoforged/neoforge/Mob getData()V 1"), references(check()));
	}

	@Test
	void theSameInputsGiveTheSameBytes() throws Exception {
		Path report = dir.resolve("report.md");
		check("--markdown", report.toString());
		byte[] json = Files.readAllBytes(dir.resolve("out.json"));
		byte[] markdown = Files.readAllBytes(report);
		// The same classes, in a jar written in another order.
		game = new Jar()
				.add(Jar.type(ENTITY))
				.add(Jar.type(LEVEL).field(Opcodes.ACC_PRIVATE, "seed", "J"))
				.write(dir.resolve("game.jar"));
		check("--markdown", report.toString());
		assertTrue(Arrays.equals(json, Files.readAllBytes(dir.resolve("out.json"))), "the JSON changed");
		assertTrue(Arrays.equals(markdown, Files.readAllBytes(report)), "the markdown changed");
		assertTrue(new String(markdown).contains("| game | 4 | 1 | 2 |"), new String(markdown));
	}

	private String failure(String... arguments) {
		return assertThrows(InputException.class, () -> ApiCheck.run(new PrintStream(OutputStream.nullOutputStream()), arguments)).getMessage();
	}

	@Test
	void saysWhichInputIsMissingOrBroken() throws Exception {
		Path broken = Files.writeString(dir.resolve("broken"), "not one of these");
		assertContains("Unknown option --nonsense", failure(arguments("out.json", "--nonsense", "1")));
		assertContains("--api is missing", failure("neoforge", "--game", "g", "--libraries", "l"));
		assertContains("--out is given twice", failure(arguments("out.json", "--out", "again")));
		assertContains("--additions needs a value", failure(arguments("out.json", "--additions")));
		assertContains("No such file: " + dir.resolve("none.json"), failure(arguments("o", "--additions", dir.resolve("none.json").toString())));
		assertContains("Cannot read the additions", failure(arguments("o", "--additions", broken.toString())));
		Path numbers = Files.writeString(dir.resolve("numbers.json"), "{\"a\": [1]}");
		assertContains("not a list of names", failure(arguments("o", "--additions", numbers.toString())));
		assertContains("Cannot read the class shapes", failure(arguments("o", "--shapes", broken.toString())));
		assertContains("Not a table of class shapes", failure(arguments("o", "--shapes", numbers.toString())));
		assertContains("Cannot read the class tweaker", failure(arguments("o", "--tweaks", broken.toString())));

		Path goodApi = api;
		api = broken;
		assertContains("Not a readable jar: " + broken, failure(arguments("o")));
		api = new Jar().file("readme.txt", "no classes").write(dir.resolve("empty.jar"));
		assertContains("The API jar holds no classes", failure(arguments("o")));
		api = new Jar().add(Jar.type(API)).file("net/neoforged/neoforge/Broken.class", "junk").write(dir.resolve("broken.jar"));
		assertContains("Broken class in the API jar: net/neoforged/neoforge/Broken", failure(arguments("o")));
		api = goodApi;

		Path goodPlatform = platform;
		platform = dir.resolve("gone.jar");
		assertContains("No such file: " + platform, failure(arguments("o")));
		platform = goodPlatform;
		libraries = dir.resolve("nowhere");
		assertContains("No such library folder or jar", failure(arguments("o")));
	}

	/** A game that already has the platform's names, as one that Fabric Loader renamed has. */
	@Test
	void checksForgeAsItIsWhereTheNamesAreAlreadyTheSame() throws Exception {
		String[] arguments = arguments("forge.json");
		arguments[0] = "forge-renamed";
		ApiCheck.run(new PrintStream(OutputStream.nullOutputStream()), arguments);
		Map<String, Object> report = read(dir.resolve("forge.json"));
		assertEquals("forge", report.get("platform"));
		assertEquals(List.of(MISSING_CLASS, MISSING_ATTACH, MISSING_DATA, PRIVATE_SEED).stream().sorted().toList(),
				references(report).stream().sorted().toList());
		assertTrue(!report.containsKey("own"), "none of ours were asked for");
	}

	@Test
	void takesNoMappingsForNamesThatAreAlreadyTheSame() {
		String[] arguments = arguments("out.json", "--intermediary", "intermediary.jar");
		arguments[0] = "forge-renamed";
		assertContains("Unknown option --intermediary", failure(arguments));
	}

	@Test
	void listsApartWhatOurOwnClassesCantResolve() throws Exception {
		api = new Jar()
				.add(Jar.type("io/github/cmdralph/Ours").code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use", "()V",
						code -> code.visitMethodInsn(Opcodes.INVOKESTATIC, "net/neoforged/fml/Loader", "gone", "()V", false)))
				.add(Jar.type(API).code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use", "()V",
						code -> code.visitMethodInsn(Opcodes.INVOKESTATIC, "net/neoforged/fml/Loader", "lost", "()V", false)))
				.write(dir.resolve("ours.jar"));
		List<?> own = (List<?>) check("--own", "io/github/cmdralph/").get("own");
		assertEquals(1, own.size(), own.toString());
		assertContains("-> net/neoforged/fml/Loader gone()V", (String) own.get(0));
		assertEquals(List.of(), check("--own", "io/github/nobody/").get("own"));
	}

	static void assertContains(String expected, String actual) {
		assertTrue(actual.contains(expected), actual);
	}
}
