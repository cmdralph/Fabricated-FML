package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/** Which methods lose their last caller to the hooks. */
class UncalledMethodsTest {
	private static final Map<String, String> OTHERS = Map.of("g/Face", "package g; public interface Face { void shown(); }",
			"g/Shut", """
					package g;
					public final class Shut implements Face {
						public void shown() { }
						public void own() { }
					}
					""");

	private static Map<String, byte[]> compile(String world) {
		Map<String, String> sources = new TreeMap<>(OTHERS);
		sources.putAll(FLAGS);
		sources.put("g/World", "package g; public class World { " + world + " }");
		return Compiled.compile(sources, Map.of());
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	private static MethodNode method(Map<String, byte[]> classes, String name) {
		return node(classes.get("g/World.class")).methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
	}

	/** The game's flag for what it does only while it is developed, as 26.x and 1.20.1 name it; not a constant, as there. */
	private static final Map<String, String> FLAGS = Map.of("net/minecraft/SharedConstants",
			"package net.minecraft; public class SharedConstants { public static boolean IS_RUNNING_IN_IDE; public static boolean other; }",
			"net/minecraft/util/DevUtil",
			"package net.minecraft.util; public class DevUtil { public static boolean IS_RUNNING_IN_IDE; }",
			"net/minecraft/class_155", "package net.minecraft; public class class_155 { public static boolean field_1125; }");

	/** What is uncalled when these methods of the world get the platform's code, with code of the platform's besides. */
	private static Map<String, Set<String>> uncalled(String game, String platform, List<ClassNode> code, String... hooks) throws Exception {
		Map<String, byte[]> before = compile(game);
		Map<String, byte[]> after = compile(platform);
		List<MethodNode> recipes = new ArrayList<>();
		for (String hook : hooks) recipes.add(MethodRecipes.write("g/World", method(before, hook), method(after, hook)));
		return find(before, after, code, recipes);
	}

	private static Map<String, Set<String>> find(Map<String, byte[]> before, Map<String, byte[]> after, List<ClassNode> code, List<MethodNode> recipes)
			throws Exception {
		Map<String, byte[]> files = Map.of(ClassRecipes.HOOKS + "g/World" + ClassRecipes.SUFFIX,
				ClassRecipes.write(node(before.get("g/World.class")), recipes, List.of()));
		Map<String, byte[]> classes = new TreeMap<>();
		before.forEach((path, data) -> classes.put(path.substring(0, path.length() - ".class".length()), data));
		return new UncalledMethods(files, name -> {
			byte[] data = after.get(name + ".class");
			if (data != null) return node(data);
			if (!name.startsWith("java/")) return null;
			ClassNode object = new ClassNode();
			object.name = name;
			return object;
		}, code).find(classes);
	}

	private static Map<String, Set<String>> uncalled(String game, String platform, String... hooks) throws Exception {
		return uncalled(game, platform, List.of(), hooks);
	}

	private static Map<String, Set<String>> by(String method, String... hooks) {
		return Map.of("g/World#" + method, Set.of(hooks));
	}

	@Test
	void aPrivateOrStaticMethodThatNoHookCallsAnyMore() throws Exception {
		String rest = "private void a() { } static void b() { }";
		assertEquals(Map.of("g/World#a()V", Set.of("g/World#tick()V"), "g/World#b()V", Set.of("g/World#tick()V")),
				uncalled("public void tick() { a(); b(); } " + rest, "public void tick() { } " + rest, "tick"));
	}

	@Test
	void whatOnlyAnUncalledOneCalledIsUncalledToo() throws Exception {
		String rest = "private void a() { b(); } private void b() { }";
		assertEquals(Map.of("g/World#a()V", Set.of("g/World#tick()V"), "g/World#b()V", Set.of("g/World#tick()V")),
				uncalled("public void tick() { a(); } " + rest, "public void tick() { } " + rest, "tick"));
	}

	@Test
	void everyHookThatTookACall() throws Exception {
		String rest = "private void a() { }";
		assertEquals(by("a()V", "g/World#tick()V", "g/World#rest()V"),
				uncalled("public void tick() { a(); } public void rest() { a(); } " + rest, "public void tick() { } public void rest() { } " + rest,
						"tick", "rest"));
	}

	@Test
	void aMethodThatIsStillCalledOrHandedOn() throws Exception {
		String rest = "public void rest() { a(); } private void a() { }";
		assertEquals(Map.of(), uncalled("public void tick() { a(); } " + rest, "public void tick() { } " + rest, "tick"));
		String handed = "static void a() { }";
		assertEquals(Map.of(), uncalled("public Runnable tick() { a(); return null; } " + handed,
				"public Runnable tick() { return World::a; } " + handed, "tick"));
	}

	@Test
	void aLambdaOfAHooksCallsForTheHook() throws Exception {
		String rest = "static void a() { } static void run(Runnable task) { task.run(); }";
		assertEquals(Map.of("g/World#a()V", Set.of("g/World#tick()V")),
				uncalled("public void tick() { run(() -> a()); } " + rest, "public void tick() { run(null); } " + rest, "tick").entrySet().stream()
						.filter(entry -> entry.getKey().endsWith("#a()V"))
						.collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
	}

	/** A lambda has a name like any method where the game's names aren't the compiler's, and its new body goes with its maker's. */
	@Test
	void aLambdaWithAnyNameWhoseBodyNoLongerCalls() throws Exception {
		String rest = "static void a() { } static void run(Runnable task) { task.run(); }";
		Map<String, byte[]> before = renamed(compile("public void tick() { run(() -> a()); } " + rest), "method_1");
		Map<String, byte[]> after = renamed(compile("public void tick() { run(() -> { }); } " + rest), "method_1");
		// As the generator writes it: a call site that names a lambda of the class is written, so that the lambda is found.
		MethodNode maker = MethodRecipes.write("g/World", method(before, "tick"),
				method(renamed(compile("public void tick() { run(() -> { }); } " + rest), "method_2"), "tick"));
		for (AbstractInsnNode insn : maker.instructions) {
			if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
			for (int i = 0; i < dynamic.bsmArgs.length; i++) {
				if (dynamic.bsmArgs[i] instanceof Handle handle && handle.getName().equals("method_2")) {
					dynamic.bsmArgs[i] = new Handle(handle.getTag(), handle.getOwner(), "method_1", handle.getDesc(), handle.isInterface());
				}
			}
		}
		List<MethodNode> recipes = List.of(maker, MethodRecipes.write("g/World", method(before, "method_1"), method(after, "method_1")));
		assertEquals(by("a()V", "g/World#tick()V"), find(before, after, List.of(), recipes));
	}

	/** The classes with the compiler's lambda of {@code tick} under another name. */
	private static Map<String, byte[]> renamed(Map<String, byte[]> classes, String name) {
		Map<String, byte[]> renamed = new TreeMap<>(classes);
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(classes.get("g/World.class"))
				.accept(new ClassRemapper(writer, new SimpleRemapper(Opcodes.ASM9, Map.of("g/World.lambda$tick$0()V", name))), 0);
		renamed.put("g/World.class", writer.toByteArray());
		return renamed;
	}

	@Test
	void aRuleTakesAMethodOffTheList() {
		HookRules rules = HookRules.parse("uncalled a/B#x()V # why\nuncalled [1.2-1.2] a/B#y()V", "26.3");
		Map<String, Set<String>> client = new TreeMap<>(Map.of("a/B#x()V", Set.of("a/B#t()V"), "a/B#z()V", Set.of()));
		Map<String, Set<String>> server = new TreeMap<>(Map.of("a/B#x()V", Set.of()));
		UncalledMethods.allow(rules.uncalled(), List.of(client, server));
		assertEquals(Set.of("a/B#z()V"), client.keySet());
		assertEquals(Set.of(), server.keySet());
	}

	@Test
	void aRuleThatTakesNothingOffFails() {
		IllegalStateException stale = assertThrows(IllegalStateException.class,
				() -> UncalledMethods.allow(List.of("a/B#x()V"), List.of(new TreeMap<>())));
		assertEquals("Rules of the hooks that find nothing: [uncalled a/B#x()V]", stale.getMessage());
	}

	/** As the game's blocks' drawing: it could be overridden, but nothing does, so only calls of it run it. */
	@Test
	void anOverridableMethodThatNoClassOverrides() throws Exception {
		String rest = "public void a() { c(); } protected void b() { } private void c() { }";
		assertEquals(Map.of("g/World#a()V", Set.of("g/World#tick()V"), "g/World#b()V", Set.of("g/World#tick()V"), "g/World#c()V",
				Set.of("g/World#tick()V")), uncalled("public void tick() { a(); b(); } " + rest, "public void tick() { } " + rest, "tick"));
	}

	/** One the game never calls is for others to call, and what it calls runs with it. */
	@Test
	void anOverridableMethodThatTheGameNeverCalledSaysNothing() throws Exception {
		String rest = "public void api() { a(); } private void a() { }";
		assertEquals(Map.of(), uncalled("public void tick() { a(); } " + rest, "public void tick() { } " + rest, "tick"));
	}

	/** What another class's method may take the place of can be called by more than its name. */
	@Test
	void aMethodThatCanBeReachedOtherwiseIsNoneOfThese() throws Exception {
		String open = "public void a() { } protected void b() { } "
				+ "public static class Sub extends World { @Override public void a() { } @Override protected void b() { } }";
		assertEquals(Map.of(), uncalled("public void tick() { a(); b(); } " + open, "public void tick() { } " + open, "tick"));
		String shut = "public void tick() { Shut shut = new Shut(); shut.shown(); shut.own(); }";
		assertEquals(Map.of("g/Shut#own()V", Set.of("g/World#tick()V")),
				uncalled(shut, "public void tick() { new Shut(); }", "tick"));
	}

	@Test
	void aMethodThatFulfilsAnInterfaceForASubclass() throws Exception {
		for (String kind : List.of("", "final ")) {
			String rest = "public " + kind + "void shown() { } public static class Sub extends World implements Face { }";
			assertEquals(Map.of(), uncalled("public void tick() { shown(); } " + rest, "public void tick() { } " + rest, "tick"), kind);
		}
	}

	@Test
	void aMethodThatAClassOfThePlatformsOverrides() throws Exception {
		String rest = "public void a() { }";
		ClassNode sub = node(Compiled.compile(Map.of("p/Sub", "package p; public class Sub extends g.World { @Override public void a() { } }"),
				compile(rest)).get("p/Sub.class"));
		assertEquals(Map.of(), uncalled("public void tick() { a(); } " + rest, "public void tick() { } " + rest, List.of(sub), "tick"));
	}

	/** The platform may give a class an interface, as its class tweaker does, and call the method through that. */
	@Test
	void aMethodThatThePlatformCallsThroughAnInterfaceOfItsOwn() throws Exception {
		Map<String, byte[]> before = compile("public void tick() { shown(); } public void shown() { }");
		Map<String, byte[]> after = compile("public void tick() { } public void shown() { }");
		Map<String, byte[]> given = new TreeMap<>(after);
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(after.get("g/World.class")).accept(new ClassVisitor(Opcodes.ASM9, writer) {
			@Override
			public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
				super.visit(version, access, name, signature, superName, new String[] { "g/Face" });
			}
		}, 0);
		given.put("g/World.class", writer.toByteArray());
		List<MethodNode> recipes = List.of(MethodRecipes.write("g/World", method(before, "tick"), method(after, "tick")));
		assertEquals(Map.of(), find(before, given, List.of(), recipes));
	}

	@Test
	void aConstructorThatNoHookCallsAnyMore() throws Exception {
		String rest = "public World() { } public World(int size) { }";
		assertEquals(by("<init>()V", "g/World#copy()Lg/World;"),
				uncalled("public World copy() { return new World(); } " + rest, "public World copy() { return new World(1); } " + rest, "copy"));
	}

	@Test
	void aMethodThatTheGameNeverCallsSaysNothingOfTheHooks() throws Exception {
		String rest = "private void a() { b(); } private void b() { }";
		assertEquals(Map.of(), uncalled("public void tick() { } " + rest, "public void tick() { System.gc(); } " + rest, "tick"));
	}

	/** As the game's self-tests, which no player's game runs with the hooks or without them. */
	@Test
	void whatTheGameRunsOnlyWhileItIsDevelopedSaysNothing() throws Exception {
		String rest = "private void check() { deep(); } private static void more() { } private void deep() { more(); shown(); } public void shown() { }";
		for (String flag : List.of("net.minecraft.SharedConstants.IS_RUNNING_IN_IDE", "net.minecraft.util.DevUtil.IS_RUNNING_IN_IDE",
				"net.minecraft.class_155.field_1125")) {
			assertEquals(Map.of(), uncalled("public void tick() { if (" + flag + ") check(); } " + rest, "public void tick() { } " + rest, "tick"), flag);
		}
	}

	/** Only what needs the flag is left out: not what runs without it, beside it or by another flag. */
	@Test
	void whatRunsForAPlayerCounts() throws Exception {
		String flag = "net.minecraft.SharedConstants.IS_RUNNING_IN_IDE";
		String rest = "private void a() { }";
		for (String game : List.of("if (!" + flag + ") a();", "if (" + flag + ") System.gc(); a();", "if (net.minecraft.SharedConstants.other) a();",
				"if (" + flag + ") System.gc(); else a();", "if (net.minecraft.SharedConstants.other || " + flag + ") a();")) {
			assertEquals(by("a()V", "g/World#tick()V"), uncalled("public void tick() { " + game + " } " + rest, "public void tick() { } " + rest, "tick"),
					game);
		}
	}

	@Test
	void whatThePlatformsOwnCodeCallsIsCalled() throws Exception {
		String rest = "static void a() { }";
		ClassNode caller = node(Compiled.compile(Map.of("p/Caller", "package p; public class Caller { public void call() { g.World.a(); } }"),
				compile("public static void a() { }")).get("p/Caller.class"));
		assertEquals(Map.of(), uncalled("public void tick() { a(); } " + rest, "public void tick() { } " + rest, List.of(caller), "tick"));
	}
}
