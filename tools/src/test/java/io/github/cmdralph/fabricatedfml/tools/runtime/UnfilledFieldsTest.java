package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/** Which fields of the platform's a constructor of the game's leaves unset. */
class UnfilledFieldsTest {
	private static final String GAME = "public World() { } public World(int size) { }";
	/** The platform takes a name where the game takes nothing. */
	private static final String PLATFORM = "public String name; public World(String given) { name = given; } "
			+ "public World(int size) { name = \"sized\"; }";
	private static final String NAME = "name:Ljava/lang/String;";

	private static Map<String, byte[]> compile(String world) {
		return Compiled.compile(Map.of("g/World", "package g; public class World { " + world + " }"), Map.of());
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	/** A platform's class that reads the field, so that it matters. */
	private static ClassNode reader(Map<String, byte[]> patched) {
		return node(Compiled.compile(Map.of("p/Reader", "package p; public class Reader { String read(g.World w) { return w.name; } }"),
				patched).get("p/Reader.class"));
	}

	/** The gaps when the world gets the platform's fields and the hooks on these constructors. */
	private static List<String> gaps(String game, String platform, boolean isRead, String... hooks) throws Exception {
		Map<String, byte[]> before = compile(game);
		Map<String, byte[]> after = compile(platform);
		ClassNode old = node(before.get("g/World.class"));
		ClassNode now = node(after.get("g/World.class"));
		List<MethodNode> recipes = new ArrayList<>();
		for (String hook : hooks) recipes.add(MethodRecipes.write("g/World", method(old, hook), method(now, hook)));
		List<FieldNode> fields = now.fields.stream().filter(field -> old.fields.stream().noneMatch(one -> one.name.equals(field.name))).toList();
		Map<String, byte[]> files = new TreeMap<>();
		files.put(ClassRecipes.MEMBERS + "g/World" + ClassRecipes.SUFFIX, ClassRecipes.write(old, List.of(), fields));
		if (!recipes.isEmpty()) {
			files.put(ClassRecipes.HOOKS + "g/World" + ClassRecipes.SUFFIX,
					ClassRecipes.write(node(before.get("g/World.class")), recipes, List.of()));
		}
		Map<String, byte[]> classes = new TreeMap<>();
		before.forEach((path, data) -> classes.put(path.substring(0, path.length() - ".class".length()), data));
		List<ClassNode> code = isRead ? List.of(reader(after)) : List.of();
		return new UnfilledFields(files, name -> after.containsKey(name + ".class") ? node(after.get(name + ".class")) : null, code)
				.find(classes).stream().map(UnfilledFields.Gap::key).toList();
	}

	private static MethodNode method(ClassNode owner, String key) {
		return owner.methods.stream().filter(method -> key.equals(method.name + method.desc)).findFirst().orElseThrow();
	}

	@Test
	void aConstructorThatThePlatformRemovedOrThatStaysTheGames() throws Exception {
		assertEquals(List.of("g/World#<init>()V " + NAME, "g/World#<init>(I)V " + NAME), gaps(GAME, PLATFORM, true));
		// The hook on one gives it the platform's form, which sets the field.
		assertEquals(List.of("g/World#<init>()V " + NAME), gaps(GAME, PLATFORM, true, "<init>(I)V"));
	}

	@Test
	void aConstructorThatHandsOverToOneThatSetsIt() throws Exception {
		assertEquals(List.of(), gaps("public World() { this(1); } public World(int size) { }",
				"public String name; public World(int size) { name = \"sized\"; }", true, "<init>(I)V"));
	}

	@Test
	void aFieldThatNothingReadsOrThatThePlatformLeavesUnsetToo() throws Exception {
		assertEquals(List.of(), gaps(GAME, PLATFORM, false));
		assertEquals(List.of(), gaps(GAME, "public String name; public World(String given) { name = null; } public World(int size) { }", true));
	}

	@Test
	void aRuleOrAFieldGivenByHandSettlesAGap() {
		UnfilledFields.Gap gap = new UnfilledFields.Gap("g/World#<init>()V", NAME, Set.of("local 1 of <init>(Ljava/lang/String;)V"));
		HookRules rules = HookRules.parse("unfilled g/World#<init>()V " + NAME + " # why", "26.3");
		UnfilledFields.check(List.of(gap), rules.unfilled(), Set.of());
		UnfilledFields.check(List.of(gap), Set.of(), Set.of("g/World#" + NAME));
	}

	@Test
	void whatNothingSettlesAndARuleThatSettlesNothingFail() {
		UnfilledFields.Gap gap = new UnfilledFields.Gap("g/World#<init>()V", NAME, Set.of("the constant x"));
		IllegalStateException open = assertThrows(IllegalStateException.class, () -> UnfilledFields.check(List.of(gap), Set.of(), Set.of()));
		assertTrue(open.getMessage().endsWith("\n  g/World#<init>()V leaves " + NAME + " unset; the platform's give it the constant x"),
				open.getMessage());
		IllegalStateException stale = assertThrows(IllegalStateException.class,
				() -> UnfilledFields.check(List.of(), Set.of("g/World#<init>()V " + NAME), Set.of()));
		assertEquals("Rules of the hooks that find nothing: unfilled [g/World#<init>()V " + NAME + "]", stale.getMessage());
	}
}
