package io.github.cmdralph.fabricatedfml.tools.names;

import static io.github.cmdralph.fabricatedfml.tools.names.Versions.ABSTRACT;
import static io.github.cmdralph.fabricatedfml.tools.names.Versions.PUBLIC;
import static io.github.cmdralph.fabricatedfml.tools.names.Versions.contract;
import static io.github.cmdralph.fabricatedfml.tools.names.Versions.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;

/**
 * A generic class {@code a} with a subclass {@code b} that specializes its method, two interfaces {@code c} and {@code d}
 * whose unrelated methods share an SRG name, and a class {@code e} of the second.
 */
class NamesCommandTest {
	private static final String OBJECT = "java/lang/Object";
	private static final int BRIDGE = Opcodes.ACC_PUBLIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC;
	private static final int STATIC = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
	private static final int PRIVATE = Opcodes.ACC_PRIVATE;

	private static final String TABLE = """
			names 1
			c game/Generic game/class_1
			c game/Left game/class_3
			c game/Right game/class_4
			c game/RightOne game/class_5
			c game/Special game/class_2
			m f_1_ field_1
			m f_2_ b
			m m_4_ method_4
			m m_6_ method_21
			m m_8_ method_8
			m m_9_ p
			o game/Generic UP field_3
			o game/Generic m_4_ (Ljava/lang/Object;)V method_4
			o game/Left m_6_ ()Lgame/Generic; method_20
			o game/Right m_6_ ()Lgame/Special; method_21
			o game/Special m_4_ (Ljava/lang/String;)V method_5
			b game/Special m_4_ (Ljava/lang/Object;)V method_4
			o game/Special compareTo (Lgame/Special;)I method_10
			b game/Special compareTo (Ljava/lang/Object;)I compareTo
			""";

	@TempDir
	Path dir;

	private Versions game;

	@BeforeEach
	void version() {
		game = new Versions(dir).obfuscated(
				type("a", OBJECT)
						.member(PUBLIC, "a", "I")
						.member(PUBLIC, "b", "I")
						.member(STATIC, "c", "La;")
						.member(PUBLIC, "a", "(Ljava/lang/Object;)V")
						.member(PRIVATE, "p", "()V")
						.member(STATIC, "main", "([Ljava/lang/String;)V")
						.member(PUBLIC, "<init>", "()V"),
				type("b", "a", "java/lang/Comparable")
						.member(PUBLIC, "a", "(Ljava/lang/String;)V")
						.member(BRIDGE, "a", "(Ljava/lang/Object;)V")
						.member(PUBLIC, "p", "()V")
						.member(PUBLIC, "compareTo", "(Lb;)I")
						.member(BRIDGE, "compareTo", "(Ljava/lang/Object;)I"),
				contract("c").member(ABSTRACT, "a", "()La;"),
				contract("d").member(ABSTRACT, "a", "()Lb;"),
				type("e", OBJECT, "d"));
		game.renamed(
				type("game/class_1", OBJECT)
						.member(PUBLIC, "field_1", "I")
						.member(PUBLIC, "b", "I")
						.member(STATIC, "field_3", "Lgame/class_1;")
						.member(PUBLIC, "method_4", "(Ljava/lang/Object;)V")
						.member(PRIVATE, "method_8", "()V")
						.member(STATIC, "main", "([Ljava/lang/String;)V")
						.member(PUBLIC, "<init>", "()V"),
				type("game/class_2", "game/class_1", "java/lang/Comparable")
						.member(PUBLIC, "method_5", "(Ljava/lang/String;)V")
						.member(BRIDGE, "method_4", "(Ljava/lang/Object;)V")
						.member(PUBLIC, "p", "()V")
						.member(PUBLIC, "method_10", "(Lgame/class_2;)I")
						.member(BRIDGE, "compareTo", "(Ljava/lang/Object;)I"),
				contract("game/class_3").member(ABSTRACT, "method_20", "()Lgame/class_1;"),
				contract("game/class_4").member(ABSTRACT, "method_21", "()Lgame/class_2;"),
				type("game/class_5", OBJECT, "game/class_4"));
		game.mojang.append("""
				game.Generic -> a:
				    int secretCounter -> a
				    1:1:void secretTick(java.lang.Object) -> a
				game.Special -> b:
				    void secretSpecialTick(java.lang.String) -> a
				game.Left -> c:
				game.Right -> d:
				game.RightOne -> e:
				""");
		game.tsrg.append("""
				a net/minecraft/src/C_1_ 1
				\ta f_1_ 1
				\tb f_2_ 2
				\tc UP 3
				\ta (Ljava/lang/Object;)V m_4_ 4
				\t\t0 o p_1_ 1
				\tp ()V m_8_ 8
				\t\tstatic
				\tmain ([Ljava/lang/String;)V main 5
				\t<init> ()V <init> 6
				b net/minecraft/src/C_2_ 2
				\ta (Ljava/lang/String;)V m_4_ 4
				\ta (Ljava/lang/Object;)V m_4_ 4
				\tp ()V m_9_ 9
				\tcompareTo (Lb;)I compareTo 10
				\tcompareTo (Ljava/lang/Object;)I compareTo 11
				c net/minecraft/src/C_3_ 3
				\ta ()La; m_6_ 6
				d net/minecraft/src/C_4_ 4
				\ta ()Lb; m_6_ 6
				e net/minecraft/src/C_5_ 5
				""");
		game.tiny.append("""
				CLASS\ta\tgame/class_1
				CLASS\tb\tgame/class_2
				CLASS\tc\tgame/class_3
				CLASS\td\tgame/class_4
				CLASS\te\tgame/class_5
				FIELD\ta\tI\ta\tfield_1
				FIELD\ta\tLa;\tc\tfield_3
				METHOD\ta\t(Ljava/lang/Object;)V\ta\tmethod_4
				METHOD\ta\t()V\tp\tmethod_8
				METHOD\tb\t(Ljava/lang/String;)V\ta\tmethod_5
				METHOD\tb\t(Lb;)I\tcompareTo\tmethod_10
				METHOD\tc\t()La;\ta\tmethod_20
				METHOD\td\t()Lb;\ta\tmethod_21
				""");
	}

	private String fails(Path... jars) {
		IOException failure = assertThrows(IOException.class, () -> game.make(jars));
		assertFalse(Files.exists(game.out()), "a table that fails a check must not be written");
		return failure.getMessage();
	}

	private static void assertContains(String text, String part) {
		assertTrue(text.contains(part), () -> part + " is not in: " + text);
	}

	@Test
	void theTableSaysWhatIsCalledOtherwiseAndMatchesTheRenamedGame() throws Exception {
		assertEquals(TABLE, game.make(game.renamedJar("renamed.jar", game.renamed)));
	}

	@Test
	void whatTheServersJarLacksIsOfTheClientOnly() throws Exception {
		game.clientOnly.add("e");
		game.clientOnly.add("d");
		assertEquals(TABLE + "x game/class_4\nx game/class_5\n", game.make());
	}

	/** The row for a class that is not in the plain games stands behind those of the classes that are. */
	@Test
	void theNamedClassesThatPatchesNestInTheGamesAreCalledAfterThem() throws Exception {
		game.clientOnly.add("e");
		game.patched.addAll(List.of("game/Special", "game/Special$1", "game/Special$Added$Deeper", "game/Special$Added",
				"game/Special$2$Inner", "game/Special$Added$1", "game/Special$1Local", "game/RightOne$Own", "game/Unrelated$Added",
				"game/Added"));
		String names = game.make(game.renamedJar("renamed.jar", game.renamed));

		List<String> rows = names.lines().filter(line -> line.startsWith("c ") && line.contains("$")).toList();
		assertEquals(List.of("c game/RightOne$Own game/class_5$Own", "c game/Special$Added game/class_2$Added",
				"c game/Special$Added$Deeper game/class_2$Added$Deeper"), rows);
		assertEquals(List.of("x game/class_5", "x game/class_5$Own"), names.lines().filter(line -> line.startsWith("x ")).toList());
		assertEquals(TABLE.lines().filter(line -> !line.startsWith("c ")).toList(),
				names.lines().filter(line -> !line.startsWith("c ") && !line.startsWith("x ")).toList());
	}

	@Test
	void anAddedClassThatWouldBeCalledAsOneOfTheGamesIsFails() {
		// A class that the game has under the name that the added one would get.
		game.obfuscated(type("f", OBJECT));
		game.mojang.append("game.Taken -> f:\n");
		game.tsrg.append("f net/minecraft/src/C_6_ 6\n");
		game.tiny.append("CLASS\tf\tgame/class_1$Added\n");
		game.patched.add("game/Generic$Added");

		assertContains(fails(), "game/Generic$Added that a patch adds would be called game/class_1$Added");
	}

	@Test
	void aServersJarWithClassesThatTheClientsLacksFails() {
		game.serverOnly.put("zz", type("zz", OBJECT));
		assertContains(fails(), "the server's jar has classes that the client's lacks");
	}

	@Test
	void theRenamedGameNeedNotBeThere() throws Exception {
		assertEquals(TABLE, game.make());
	}

	@Test
	void noMemberNameOfMojangsFileGetsIntoTheTable() throws Exception {
		assertFalse(game.make().contains("secret"));
	}

	@Test
	void theTableDoesNotDependOnTheOrderOfTheInputs() throws Exception {
		String first = game.make();
		String[] lines = game.tiny.toString().split("\n");
		game.tiny.setLength(0);
		game.tiny.append(lines[0]).append('\n');
		for (int i = lines.length - 1; i > 0; i--) game.tiny.append(lines[i]).append('\n');
		Map<String, Versions.Type> backwards = new LinkedHashMap<>();
		game.obfuscated.keySet().stream().sorted(Comparator.reverseOrder()).forEach(name -> backwards.put(name, game.obfuscated.get(name)));
		game.obfuscated.clear();
		game.obfuscated.putAll(backwards);
		assertEquals(first, game.make());
	}

	@Test
	void theServersJarProvesTheClassesItHas() throws Exception {
		Map<String, Versions.Type> server = new LinkedHashMap<>(game.renamed);
		server.remove("game/class_5");
		Path client = game.renamedJar("client-renamed.jar", game.renamed);
		assertEquals(TABLE, game.make(client, game.renamedJar("server-renamed.jar", server)));
		Files.delete(game.out());
		assertContains(fails(game.renamedJar("alone.jar", server)), "No renamed jar has game/class_5, which is game/RightOne");
	}

	@Test
	void aNameThatTheRenamedGameDoesNotHaveFails() throws Exception {
		game.renamed(contract("game/class_3").member(ABSTRACT, "method_99", "()Lgame/class_1;"));
		assertContains(fails(game.renamedJar("renamed.jar", game.renamed)),
				"game/Left: the table has method_20 ()Lgame/class_1;");
	}

	@Test
	void whatTheTableDoesNotReachInTheRenamedGameFails() throws Exception {
		game.renamed(type("game/class_5", OBJECT, "game/class_4").member(PUBLIC, "method_50", "()V"), type("game/class_6", OBJECT));
		String message = fails(game.renamedJar("renamed.jar", game.renamed));
		assertContains(message, "game/RightOne: the table has no more members");
		assertContains(message, "game/class_6, which is no class of the game");
	}

	@Test
	void unrelatedMethodsOfOneDescriptorAndTwoNamesFail() {
		game.obfuscated(contract("d").member(ABSTRACT, "a", "()La;"));
		game.tsrg.replace(game.tsrg.indexOf("\ta ()Lb; m_6_"), game.tsrg.indexOf("e net/"), "\ta ()La; m_6_ 6\n");
		game.tiny.replace(game.tiny.indexOf("METHOD\td"), game.tiny.length(), "METHOD\td\t()La;\ta\tmethod_21\n");
		String message = fails();
		assertContains(message, "No one method of m_6_");
		assertContains(message, "game/Left.()Lgame/Generic; is method_20");
		assertContains(message, "game/Right.()Lgame/Generic; is method_21");
	}

	@Test
	void unrelatedMethodsThatAsManyClassesHaveFail() {
		game.obfuscated(type("e", OBJECT));
		assertContains(fails(), "No one method of m_6_");
	}

	@Test
	void twoNamesWhereAMethodIsFirstDeclaredFail() {
		game.obfuscated(contract("c").member(ABSTRACT, "a", "()La;").member(ABSTRACT, "a", "()Lb;"));
		game.tsrg.replace(game.tsrg.indexOf("\ta ()La; m_6_"), game.tsrg.indexOf("d net/"), "\ta ()La; m_6_ 6\n\ta ()Lb; m_6_ 6\n");
		game.tiny.append("METHOD\tc\t()Lb;\ta\tmethod_22\n");
		assertContains(fails(), "game/Left.()Lgame/Special; is method_22");
	}

	@Test
	void aFieldNameWithTwoNamesFails() {
		game.tsrg.replace(game.tsrg.indexOf("\tb f_2_"), game.tsrg.indexOf("\tc UP"), "\tb f_1_ 2\n");
		assertContains(fails(), "No one method of f_1_");
	}

	/** A search for the name has to stop at the class that keeps it, and not go on to one that renames it. */
	@Test
	void aPlainNameIsListedWhereItStaysAsWellAsWhereItDoesNot() throws Exception {
		game.obfuscated(type("e", "b", "d").member(PRIVATE, "compareTo", "(Lb;)I"));
		game.tsrg.append("\tcompareTo (Lb;)I compareTo 10\n");
		assertContains(game.make(), "o game/RightOne compareTo (Lgame/Special;)I compareTo\n");
	}

	/** A field of an interface comes before one of a superclass, which core's lookup asks first. */
	@Test
	void aFieldThatIsLookedUpInTheSuperclassFirstFails() {
		game.obfuscated(type("e", "a", "d"));
		game.obfuscated.get("a").member(STATIC, "z", "I");
		game.obfuscated.get("d").member(STATIC, "z", "I");
		game.tsrg.replace(game.tsrg.indexOf("\ta f_1_ 1"), game.tsrg.indexOf("\ta f_1_ 1"), "\tz SAME 20\n");
		game.tsrg.replace(game.tsrg.indexOf("e net/"), game.tsrg.indexOf("e net/"), "\tz SAME 20\n");
		game.tiny.append("FIELD\ta\tI\tz\tfield_30\nFIELD\td\tI\tz\tfield_31\n");
		assertContains(fails(), "game/RightOne.SAME is field_31 and looked up as field_30");
	}

	@Test
	void twoInheritedNamesForOneMethodFail() {
		game.obfuscated(contract("c").member(ABSTRACT, "r", "()V"), contract("d").member(ABSTRACT, "r", "()V"), type("e", OBJECT, "c", "d"));
		game.tsrg.replace(game.tsrg.indexOf("c net/"), game.tsrg.length(), """
				c net/minecraft/src/C_3_ 3
				\tr ()V run 12
				d net/minecraft/src/C_4_ 4
				\tr ()V run 12
				e net/minecraft/src/C_5_ 5
				""");
		game.tiny.append("METHOD\tc\t()V\tr\tmethod_30\nMETHOD\td\t()V\tr\tmethod_31\n");
		assertContains(fails(), "game/RightOne.run()V is inherited under more than one name");
	}

	/** A mixin names a method without its descriptor, and the first one of that name in the class is what it means. */
	@Test
	void theMethodsOfAClassAreListedInItsOrder() throws Exception {
		game.obfuscated(type("b", "a", "java/lang/Comparable")
				.member(PUBLIC, "a", "(Ljava/lang/String;)V")
				.member(PUBLIC, "a", "(I)V")
				.member(BRIDGE, "a", "(Ljava/lang/Object;)V")
				.member(PUBLIC, "p", "()V")
				.member(PUBLIC, "compareTo", "(Lb;)I")
				.member(BRIDGE, "compareTo", "(Ljava/lang/Object;)I"));
		game.tsrg.replace(game.tsrg.indexOf("\tp ()V m_9_"), game.tsrg.indexOf("\tcompareTo (Lb;)I"), "\ta (I)V m_4_ 4\n\tp ()V m_9_ 9\n");
		game.tiny.append("METHOD\tb\t(I)V\ta\tmethod_6\n");
		assertContains(game.make(), """
				o game/Special m_4_ (Ljava/lang/String;)V method_5
				o game/Special m_4_ (I)V method_6
				""");
	}

	@Test
	void aClassThatTheFilesOfNamesLackFails() {
		game.obfuscated(type("f", OBJECT));
		assertContains(fails(), "the class f of the jar has no Mojang or SRG names");
	}

	@Test
	void aMemberThatTheSrgFileLacksFails() {
		game.obfuscated(type("e", OBJECT, "d").member(PUBLIC, "z", "()V"));
		assertContains(fails(), "no SRG name for e.z()V");
	}

	@Test
	void brokenFilesOfNamesFail() {
		game.mojang.append("    int fine -> a\ngame.Broken\n");
		assertContains(fails(), "no class of a Mojang mappings file");
		game.mojang.setLength(0);
		assertContains(fails(), "No class names");
	}

	@Test
	void brokenSrgFilesFail() {
		String whole = game.tsrg.toString();
		game.tsrg.append("\tz\n");
		assertContains(fails(), "no member of a class");
		game.tsrg.setLength(0);
		game.tsrg.append("tsrg2 obf srg id\n\ta f_1_ 1\n");
		assertContains(fails(), "no member of a class");
		game.tsrg.setLength(0);
		game.tsrg.append("tsrg2 obf srg id\n");
		assertContains(fails(), "No classes in");
		game.tsrg.setLength(0);
		game.tsrg.append(whole.replace("obf srg", "obf named"));
		assertContains(fails(), "No tsrg2 file from obf to srg names");
	}

	@Test
	void brokenIntermediaryTablesFail() {
		game.tiny.append("METHOD\ta\n");
		assertContains(fails(), "no line of a tiny v1 table");
		game.tiny.setLength(0);
		game.tiny.append("v1\tofficial\tintermediary\n");
		assertContains(fails(), "No classes in the table");
		game.tiny.setLength(0);
		game.tiny.append("tiny\t2\t0\n");
		assertContains(fails(), "No tiny v1 table");
	}

	@Test
	void aGameJarWithoutClassesOrWithABrokenOneFails() throws IOException {
		game.obfuscated.clear();
		assertContains(fails(), "No classes in");
		Path broken = game.renamedJar("broken.jar", Map.of());
		try (var zip = new ZipOutputStream(Files.newOutputStream(broken))) {
			zip.putNextEntry(new ZipEntry("x.class"));
			zip.write(new byte[] {1, 2, 3});
		}
		assertContains(assertThrows(IOException.class, () -> JarClass.read(broken)).getMessage(), "No class file: x.class");
	}
}
