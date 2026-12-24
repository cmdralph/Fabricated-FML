package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class RuntimeJarTest {
	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] caller(String owner) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "a/Caller", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, "call", "(L" + owner + ";)V", null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "find", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(1, 1);
		method.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void oursWinDropsGoAndServicesJoin() {
		Rules rules = Rules.parse(List.of("drop a/", "keep a/Kept.txt", "drop c.txt # why"));
		Map<String, byte[]> first = Map.of("a/Gone.txt", bytes("1"), "a/Kept.txt", bytes("2"), "b.txt", bytes("theirs"), "c.txt", bytes("3"),
				"META-INF/services/S", bytes("z.Z\n# comment\n"));
		Map<String, byte[]> second = Map.of("META-INF/services/S", bytes("y.Y # why"));
		Map<String, byte[]> merged = RuntimeJar.merge(Map.of("b.txt", bytes("ours")), List.of(first, second), rules);
		assertEquals(Set.of("a/Kept.txt", "b.txt", "META-INF/services/S"), merged.keySet());
		assertArrayEquals(bytes("ours"), merged.get("b.txt"));
		assertArrayEquals(bytes("y.Y\nz.Z\n"), merged.get("META-INF/services/S"));
	}

	@Test
	void callsGoToTheRedirect() {
		byte[] other = caller("b/Other");
		Map<String, byte[]> merged = RuntimeJar.merge(Map.of(), List.of(Map.of("a/Caller.class", caller("b/Layer"), "a/Other.class", other)),
				Rules.parse(List.of("redirect b/Layer.find()V c/Ours.find")));
		ClassNode node = new ClassNode();
		new ClassReader(merged.get("a/Caller.class")).accept(node, 0);
		MethodInsnNode call = (MethodInsnNode) node.methods.get(0).instructions.get(1);
		assertEquals("c/Ours.find(Lb/Layer;)V " + Opcodes.INVOKESTATIC, call.owner + "." + call.name + call.desc + " " + call.getOpcode());
		assertSame(other, merged.get("a/Other.class"));
	}

	@Test
	void surprisesFail() {
		assertThrows(IllegalStateException.class, () -> RuntimeJar.merge(Map.of(), List.of(Map.of()), Rules.parse(List.of("drop a/"))));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.merge(Map.of(), List.of(Map.of("a", bytes("1")), Map.of("a", bytes("2"))), Rules.parse(List.of())));
		assertThrows(IllegalArgumentException.class, () -> Rules.parse(List.of("forget a")));
	}

	@Test
	void addsWhatTheGeneratedFilesNeedOpenedToTheClassTweaker() {
		String path = "fabricated-fml/runtime.classtweaker";
		Map<String, byte[]> ours = new HashMap<>(Map.of(path, bytes("classTweaker\tv1\tofficial\naccessible\tclass\tg/A\n")));
		RuntimeJar.open(List.of(Map.of("tweaks", List.of("mutable\tfield\tg/A\tcount\tI")), Map.of("tweaks", List.of("accessible\tclass\tg/B"))), ours);
		assertEquals("classTweaker\tv1\tofficial\naccessible\tclass\tg/A\naccessible\tclass\tg/B\nmutable\tfield\tg/A\tcount\tI\n",
				new String(ours.get(path), StandardCharsets.UTF_8));
		RuntimeJar.open(List.of(Map.of("tweaks", List.of())), new HashMap<>());
		assertThrows(IllegalStateException.class,
				() -> RuntimeJar.open(List.of(Map.of("tweaks", List.of("accessible\tclass\tg/B"))), new HashMap<>()));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.open(List.of(Map.of()), ours), "a listing that says nothing is not one of this run");
	}

	@Test
	void listsWhatOurMixinsAdd() {
		Map<String, byte[]> ours = Map.of("m/A.class", CompileStubsTest.type("m/A", "g/A", List.of("added"), Map.of("<init>()V", Opcodes.ACC_PUBLIC,
						"make()Lm/A;", Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "lambda$make$0()V", Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)),
				"m/Again.class", CompileStubsTest.type("m/Again", "g/A", List.of("more"), Map.of()),
				"m/Empty.class", CompileStubsTest.type("m/Empty", "g/B", List.of(), Map.of()),
				"m/Plain.class", CompileStubsTest.type("m/Plain", null, List.of("mine"), Map.of()), "a.txt", bytes("text"));
		assertEquals(Map.of("g/A", List.of("added:I", "make()Lg/A;", "more:I")), RuntimeJar.additions(ours));
	}

	@Test
	void whatIsLeftToOurMixinsMustBeThere() {
		Map<String, Object> listing = Map.of("classes", List.of(), "left-out", List.of(Map.of("key", "g/A#x:I", "reason", "by-hand"), Map.of("key", "g/B#y:I", "reason", "unresolved")));
		RuntimeJar.requireListed(listing, Map.of("g/A", List.of("x:I")), Map.of());
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of("g/A", List.of("x:J")), Map.of()));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), Map.of()));
		// The recipes declare it and give it no value.
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), recipes(List.of("x"), Map.of())));
	}

	@Test
	void aWrittenConstructorCountsOnceItIsConverted() {
		Map<String, Object> listing = Map.of("classes", List.of(), "left-out", List.of(Map.of("key", "g/A#<init>(J)V", "reason", "by-hand")));
		Map<String, byte[]> ours = Map.of("fabricated-fml/members/g/A.recipe", CompileStubsTest.type("g/A", null, List.of(), Map.of("<init>(J)V", 0)));
		RuntimeJar.requireListed(listing, Map.of(), ours);
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), Map.of()));
	}

	@Test
	void whatIsGeneratedMustBeInItsRecipes() {
		Map<String, Object> listing = Map.of("left-out", List.of(), "classes", List.of(Map.of("target", "g/A", "fields", List.of("g/A#open:I"),
				"methods", List.of("g/A#x()V"), "constructors", List.of("g/A#<init>(J)V"))));
		Map<String, Integer> methods = Map.of("x()V", 0, "<init>(J)V", 0);
		RuntimeJar.requireListed(listing, Map.of(), recipes(List.of("open"), methods));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), recipes(List.of(), methods)));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), recipes(List.of("open"), Map.of("x()V", 0))));
		assertThrows(IllegalStateException.class,
				() -> RuntimeJar.requireListed(listing, Map.of(), recipes(List.of("open"), Map.of("<init>(J)V", 0))));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.requireListed(listing, Map.of(), Map.of()));
	}

	/** One of the two would never be used, or would undo what the other does. */
	@Test
	void whatIsGeneratedIsNotWrittenByHandToo() {
		Map<String, Object> listing = Map.of("left-out", List.of(), "classes", List.of(Map.of("target", "g/A", "fields", List.of("g/A#open:I"),
				"methods", List.of("g/A#x()V"), "constructors", List.of())));
		RuntimeJar.requireOnce(listing, Map.of("g/A", List.of("y()V", "open:J"), "g/B", List.of("x()V")));
		for (String member : List.of("x()V", "open:I")) {
			String message = assertThrows(IllegalStateException.class, () -> RuntimeJar.requireOnce(listing, Map.of("g/A", List.of("y()V", member)))).getMessage();
			assertTrue(message.contains("[g/A#" + member + "]"), message);
		}
	}

	private static Map<String, byte[]> recipes(List<String> fields, Map<String, Integer> methods) {
		return Map.of("fabricated-fml/members/g/A.recipe", CompileStubsTest.type("g/A", null, fields, methods));
	}

	@Test
	void foldersGoWhereTheyAreSaidTo(@TempDir Path temp) throws IOException {
		Files.createDirectories(temp.resolve("classes/g"));
		Files.writeString(temp.resolve("classes/g/A.class"), "1");
		Files.createDirectories(temp.resolve("recipes/g"));
		Files.writeString(temp.resolve("recipes/g/A.recipe"), "2");
		Files.writeString(temp.resolve("top.json"), "3");
		Map<String, byte[]> files = RuntimeJar.entries(temp.resolve("classes") + ",fabricated-fml/members/=" + temp.resolve("recipes") + ","
				+ temp.resolve("top.json") + "," + temp.resolve("none"));
		assertEquals(Set.of("g/A.class", "fabricated-fml/members/g/A.recipe", "top.json"), files.keySet());
		assertArrayEquals(bytes("2"), files.get("fabricated-fml/members/g/A.recipe"));
	}

	/** FML doesn't catch what a language loader throws, so its calls go through ours. */
	@Test
	void callsIntoLanguageLoadersAreGuarded() throws IOException {
		Rules rules = Rules.parse(Files.readAllLines(Path.of("..", "neoforge", "runtime.rules")));
		String loader = "net/neoforged/neoforgespi/language/IModLanguageLoader";
		String ours = "io/github/cmdralph/fabricatedfml/neoforge/LanguageLoaders.";
		assertEquals(ours + "loadMod", rules.redirect(loader, "loadMod", "(Lnet/neoforged/neoforgespi/language/IModInfo;"
				+ "Lnet/neoforged/neoforgespi/language/ModFileScanData;Ljava/lang/ModuleLayer;)Lnet/neoforged/fml/ModContainer;"));
		assertEquals(ours + "validate", rules.redirect(loader, "validate", "(Lnet/neoforged/neoforgespi/locating/IModFile;Ljava/util/Collection;"
				+ "Lnet/neoforged/neoforgespi/IIssueReporting;)V"));
	}

	/** A mod language's jar is redirected while the game starts, to the same methods as the platform's own classes are. */
	@Test
	void theRedirectsOfLanguageJarsAreTheRuntimeLibrarys() throws IOException, JsonException {
		Path neoforge = Path.of("..", "neoforge");
		Map<String, Object> platform = Json.parseObject(Files.readString(neoforge.resolve("src/main/resources/fabricated-fml/platform.json")));
		Rules rules = Rules.parse(Files.readAllLines(neoforge.resolve("runtime.rules")));
		Map<?, ?> redirects = (Map<?, ?>) platform.get("redirects");
		assertFalse(redirects.isEmpty());
		redirects.forEach((call, target) -> {
			String owner = call.toString().substring(0, call.toString().indexOf('.'));
			String rest = call.toString().substring(owner.length() + 1);
			int descriptor = rest.indexOf('(');
			assertEquals(target, rules.redirect(owner, rest.substring(0, descriptor), rest.substring(descriptor)), call.toString());
		});
	}
}
