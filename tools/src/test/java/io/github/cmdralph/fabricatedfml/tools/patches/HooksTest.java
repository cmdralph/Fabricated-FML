package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/** Which methods get a recipe, and that the game cooked with them does what the platform's does. */
class HooksTest {
	private static final String HOOK = """
			package net.neoforged;
			public class Hook {
				public static int calls;
				public static int twice(int a) { return a * 2; }
				public static int larger(int a, int b) { return 100; }
				public static void seen() { calls++; }
			}
			""";
	@TempDir
	Path folder;

	private static Built built() {
		return new Built().add("net/neoforged/Hook", HOOK);
	}

	/** The instructions of a method that a recipe file writes or copies. */
	private static List<AbstractInsnNode> recipe(Built built, String type, String method) {
		MethodNode found = built.recipe(type).methods.stream().filter(one -> (one.name + one.desc).equals(method)).findFirst().orElseThrow();
		List<AbstractInsnNode> code = new ArrayList<>();
		found.instructions.forEach(insn -> {
			if (insn.getOpcode() >= 0) code.add(insn);
		});
		return code;
	}

	private static List<String> calls(List<AbstractInsnNode> code) {
		return code.stream().filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).map(call -> call.owner + "." + call.name).toList();
	}

	private static List<String> copiedFrom(List<AbstractInsnNode> code) {
		return code.stream().filter(InvokeDynamicInsnNode.class::isInstance).map(InvokeDynamicInsnNode.class::cast).filter(Recipe::isCopy)
				.map(copy -> (String) copy.bsmArgs[0]).distinct().toList();
	}

	@Test
	void methodsArePickedByThePatchAndByNeed() throws Exception {
		Built built = built().add("net/minecraft/Patched", """
				package net.minecraft;
				public class Patched {
					public static int touched(int a) {
				-		return a + 1;
				+		return a + 2;
					}
					public static int deleted(int a) {
				-		a += 1;
						return a;
					}
					public static int plain() {
						return 3;
					}
				}
				""").add("net/minecraft/Rebuilt", """
				package net.minecraft;
				public class Rebuilt {
					public static int noise(int a) {
				-		return a + 1;
				+		return 1 + a;
					}
					public static int needs(int a) {
				-		return a;
				+		return net.neoforged.Hook.twice(a);
					}
				}
				""").unpatched("net/minecraft/Rebuilt").generate(folder);

		assertEquals(List.of("deleted(I)I changed", "touched(I)I changed"), built.listed("net/minecraft/Patched"));
		assertEquals(List.of("needs(I)I changed"), built.listed("net/minecraft/Rebuilt"));
		assertEquals(List.of(), built.leftOut());
		assertEquals(3, built.call("net/minecraft/Patched", "touched", 1));
		assertEquals(1, built.call("net/minecraft/Patched", "deleted", 1));
		assertEquals(8, built.call("net/minecraft/Rebuilt", "needs", 4));
	}

	@Test
	void aDifferenceThatOnlyTheCompilerMadeIsNoHook() throws Exception {
		Built built = built().add("net/minecraft/Color", """
				package net.minecraft;
				public enum Color { RED, GREEN }
				""").add("net/minecraft/Compiled", """
				package net.minecraft;
				public class Compiled {
					public static int numbered(Color color) {
						switch (color) {
				-			case RED: return 1;
							case GREEN: return 2;
				+			case RED: return 1;
							default: return 3;
						}
					}
					public static int slot(int a) {
						int first = Math.abs(a);
				-		a = Math.abs(first - 9);
				-		return a + first;
				+		int second = Math.abs(first - 9);
				+		return second + first;
					}
					public static int moved(Color color) {
						switch (color) {
				-			case RED: return 1;
				-			case GREEN: return 2;
				+			case RED: return 2;
				+			case GREEN: return 1;
							default: return 3;
						}
					}
				}
				""").generate(folder);

		assertEquals(List.of("moved(Lnet/minecraft/Color;)I changed"), built.listed("net/minecraft/Compiled"));
	}

	@Test
	void aLambdaBelongsToItsMakerAndKeepsTheGamesName() throws Exception {
		Built built = built().add("net/minecraft/Lambdas", """
				package net.minecraft;
				public class Lambdas {
					public static int run(int a) {
						java.util.function.IntSupplier supplier = () -> {
				-			return a + 1;
				+			return a + 10;
						};
						return supplier.getAsInt();
					}
				}
				""").generate(folder);

		assertEquals(List.of("run(I)I changed"), built.listed("net/minecraft/Lambdas"));
		assertEquals(List.of("lambda$run$0(I)I"), built.cooked("net/minecraft/Lambdas").methods.stream()
				.filter(method -> method.name.startsWith("lambda$")).map(method -> method.name + method.desc).toList());
		assertEquals(11, built.call("net/minecraft/Lambdas", "run", 1));
	}

	/** The platform's compiler may number a method's lambdas in another order than the game's: the game lacks those names only. */
	@Test
	void aLambdaThatOnlyHasAnotherNameIsNothingTheGameLacks() throws Exception {
		Built built = built().add("net/minecraft/Renumbered", """
				package net.minecraft;
				public class Renumbered {
					public static int plain(int a) {
				-		java.util.function.IntSupplier one = () -> a;
				-		java.util.function.IntSupplier two = () -> 2;
				+		java.util.function.IntSupplier two = () -> 2;
				+		java.util.function.IntSupplier one = () -> a;
						return one.getAsInt() + two.getAsInt();
					}
					public static int needing(int a) {
						java.util.function.IntSupplier supplier = () -> {
				-			return a;
				+			return net.neoforged.Hook.twice(a);
						};
						return supplier.getAsInt();
					}
				}
				""").unpatched("net/minecraft/Renumbered").generate(folder);

		assertEquals(List.of("needing(I)I changed"), built.listed("net/minecraft/Renumbered"));
		assertEquals(List.of(), built.leftOut());
		assertEquals(6, built.call("net/minecraft/Renumbered", "plain", 4));
		assertEquals(8, built.call("net/minecraft/Renumbered", "needing", 4));
	}

	/** The platform's own classes are as they were compiled, so what they need of the game has to be there for a hook that runs them. */
	@Test
	void aHookThatRunsPlatformCodeWhichNeedsWhatTheGameLacksStaysOut() throws Exception {
		Built built = built().add("net/neoforged/Widget", """
				package net.neoforged;
				public class Widget extends net.minecraft.Base {
				+	public Widget() { super(5); }
				}
				""").add("net/neoforged/Formats", """
				package net.neoforged;
				public class Formats {
				+	public static int stencil() { return net.minecraft.Base.stencil; }
					public static int plain() { return net.minecraft.Base.size; }
				}
				""").add("net/minecraft/Base", """
				package net.minecraft;
				public class Base {
					public static int size = 1;
				+	public static int stencil;
					public Base() {}
				+	public Base(int size) {}
				}
				""").add("net/minecraft/Screen", """
				package net.minecraft;
				public class Screen {
					public static void widget() {
				+		new net.neoforged.Widget();
					}
					public static int stencil() {
				-		return 0;
				+		return net.neoforged.Formats.stencil();
					}
					public static int plain() {
				-		return 0;
				+		return net.neoforged.Formats.plain();
					}
				}
				""").rules("game net/minecraft/Base#<init>(I)V").generate(folder);

		assertEquals(List.of("plain()I changed"), built.listed("net/minecraft/Screen"));
		assertTrue(built.leftOut().containsAll(List.of("net/minecraft/Screen#widget()V unresolved", "net/minecraft/Screen#stencil()I unresolved")),
				built.leftOut().toString());
		assertTrue(built.detail("net/minecraft/Screen#widget()V")
				.contains("net/minecraft/Base.<init>(I)V, named by net/neoforged/Widget.<init>()V, which it runs"),
				built.detail("net/minecraft/Screen#widget()V"));
		assertTrue(built.detail("net/minecraft/Screen#stencil()I")
				.contains("net/minecraft/Base.stencil:I, named by net/neoforged/Formats.stencil()I, which it runs"),
				built.detail("net/minecraft/Screen#stencil()I"));
		assertEquals(1, built.call("net/minecraft/Screen", "plain"));
	}

	@Test
	void methodsOnlyThePlatformHasAreAddedUnlessTheMembersBringThem() throws Exception {
		Built built = built().add("net/minecraft/Base", """
				package net.minecraft;
				public class Base {
					public int size() { return 1; }
				-	public final int fixed() { return 1; }
				+	public int fixed() { return 1; }
				}
				""").add("net/minecraft/Child", """
				package net.minecraft;
				public class Child extends Base {
				+	public int size() { return 2; }
				+	public int fixed() { return 3; }
				+	public static int extra() { return 5; }
				+	public static int member() { return 6; }
				+	public static int ours() { return 7; }
				}
				""").member("net/minecraft/Child", "member()I").byHand("net/minecraft/Child", "ours()I").generate(folder);

		assertEquals(List.of("extra()I added", "size()I overrides"), built.listed("net/minecraft/Child"));
		assertEquals(List.of("net/minecraft/Child#fixed()I final-in-superclass"), built.leftOut());
		assertEquals(5, built.call("net/minecraft/Child", "extra"));
		Object child = built.make("net/minecraft/Child");
		assertEquals(2, Built.invoke(child.getClass(), child, "size"));
	}

	@Test
	void constructorsThatOnlySetAddedFieldsAreTheMembersToDo() throws Exception {
		Built built = built().add("net/minecraft/Fields", """
				package net.minecraft;
				public class Fields {
					public int base = 1;
				+	public int added = 5;
				+	public static int extra = net.neoforged.Hook.twice(2);
				}
				""").add("net/minecraft/More", """
				package net.minecraft;
				public class More {
					public int base = 1;
				+	public int added = 5;
					public More() {
				+		net.neoforged.Hook.seen();
					}
				+	static {
				+		net.neoforged.Hook.seen();
				+	}
				}
				""").member("net/minecraft/Fields", "added:I").member("net/minecraft/Fields", "extra:I").member("net/minecraft/More", "added:I")
				.generate(folder);

		assertEquals(List.of(), built.listed("net/minecraft/Fields"));
		assertFalse(built.result.recipes().containsKey("net/minecraft/Fields"));
		assertEquals(List.of("<clinit>()V added", "<init>()V changed"), built.listed("net/minecraft/More"));
		Object more = built.make("net/minecraft/More");
		assertEquals(5, more.getClass().getField("added").get(more));
		Class<?> hook = more.getClass().getClassLoader().loadClass("net.neoforged.Hook");
		assertEquals(2, hook.getField("calls").get(null));
	}

	@Test
	void superConstructorsAreThoseOfTheGamesSuperclass() throws Exception {
		Built built = built().add("net/minecraft/Root", """
				package net.minecraft;
				public class Root {
					public final int size;
					public Root(int size) { this.size = size; }
				}
				""").add("net/neoforged/Middle", """
				package net.neoforged;
				public class Middle extends net.minecraft.Root {
					public Middle(int size) { super(size); }
					public int middle() { return 9; }
				}
				""").add("net/neoforged/Other", """
				package net.neoforged;
				public class Other extends net.minecraft.Root {
					public Other() { super(1); }
				}
				""").add("net/minecraft/Leaf", """
				package net.minecraft;
				-public class Leaf extends Root {
				+public class Leaf extends net.neoforged.Middle {
					public Leaf() {
				-		super(3);
				+		super(net.neoforged.Hook.twice(3));
					}
				}
				""").add("net/minecraft/Odd", """
				package net.minecraft;
				-public class Odd extends Root {
				+public class Odd extends net.neoforged.Other {
				-	public Odd(int size) {
				-		super(size);
				-	}
				-
					public Odd() {
				-		super(1);
				+		super();
					}
				}
				""").generate(folder);

		assertEquals(List.of("<init>()V changed"), built.listed("net/minecraft/Leaf"));
		Object leaf = built.make("net/minecraft/Leaf");
		assertEquals(6, leaf.getClass().getField("size").get(leaf));
		assertEquals(9, leaf.getClass().getMethod("middle").invoke(leaf));
		// The platform's Odd can't get its superclass, so its constructor names one that the game's doesn't have.
		assertEquals(List.of("net/minecraft/Odd#<init>()V unresolved"), built.leftOut());
		assertTrue(built.detail("net/minecraft/Odd#<init>()V").endsWith("net/minecraft/Root.<init>()V"));
	}

	private static final String BODY = """
					int sum = 0;
					for (int value : values) {
						sum += value * 3 + value / 2 + (value ^ 5) - (value & 7);
					}
					return sum;
			""";

	/** The body as lines of the platform's. */
	private static String addedBody() {
		return BODY.lines().map(line -> "+" + line).reduce("", (all, line) -> all + line + "\n");
	}

	@Test
	void codeThatMovedIsCopiedAndNeverWritten() throws Exception {
		Built built = built().add("net/minecraft/Moves", """
				package net.minecraft;
				public class Moves {
					public static int total(int[] values) {
				""" + BODY.lines().map(line -> "-" + line + "\n").reduce("", String::concat) + """
				+		return sum(values, 1);
					}
				+	public static int sum(int[] values, int factor) {
				""" + addedBody().replace("return sum;", "return sum * factor;") + """
				+	}
					public static class Inner {
				+		public static int sum(int[] values) {
				""" + addedBody() + """
				+		}
					}
				}
				""").generate(folder);

		assertEquals(List.of("sum([II)I added", "total([I)I changed"), built.listed("net/minecraft/Moves"));
		assertEquals(List.of("total([I)I"), copiedFrom(recipe(built, "net/minecraft/Moves", "sum([II)I")));
		// The nested class has no code of its own to copy it from.
		assertEquals(List.of("net/minecraft/Moves$Inner#sum([I)I vanilla-code"), built.leftOut());
		assertFalse(built.result.recipes().containsKey("net/minecraft/Moves$Inner"));
		assertEquals(built.call("net/minecraft/Moves", "sum", new int[] {4, 9}, 1), built.call("net/minecraft/Moves", "total", new int[] {4, 9}));
	}

	@Test
	void anonymousClassesOfThePlatformAreHelpers() throws Exception {
		Built built = built().add("net/minecraft/Anonymous", """
				package net.minecraft;
				public class Anonymous {
					public static String name() {
				-		return "none";
				+		Object named = new Object() {
				+			@Override
				+			public String toString() { return "helper"; }
				+		};
				+		return named.toString();
					}
					public static int sum(int[] values) {
				""" + BODY + """
					}
					public static Object adder() {
				-		return null;
				+		return new Object() {
				+			int add(int[] values) {
				""" + addedBody() + """
				+			}
				+		};
					}
				}
				""").generate(folder);

		assertEquals("helper", built.call("net/minecraft/Anonymous", "name"));
		assertEquals(Map.of("net/minecraft/Anonymous", List.of("net/minecraft/Anonymous$ffmlhook$1")), built.result.listing().get("helpers"));
		assertEquals(List.of("net/minecraft/Anonymous$ffmlhook$1"), List.copyOf(built.result.helpers().keySet()));
		assertEquals(List.of("net/minecraft/Anonymous#adder()Ljava/lang/Object; vanilla-code"), built.leftOut());
	}

	@Test
	void aSwitchReadsTheGamesTableWhereThatFits() throws Exception {
		String side = """
				package net.minecraft;
				public enum Side { A, B, C }
				""";
		Built built = built().add("net/minecraft/Side", side).add("net/minecraft/Same", """
				package net.minecraft;
				public class Same {
					public static int of(Side side) {
						switch (side) {
				-			case A: return 1;
				-			case B: return 2;
				+			case A: return 10;
				+			case B: return 20;
							default: return 0;
						}
					}
				}
				""").add("net/minecraft/Wider", """
				package net.minecraft;
				public class Wider {
					public static int of(Side side) {
						switch (side) {
							case A: return 1;
							case B: return 2;
				+			case C: return 3;
							default: return 0;
						}
					}
				}
				""").generate(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals(List.of("net/minecraft/Wider$ffmlhook$1"), List.copyOf(built.result.helpers().keySet()));
		assertEquals(20, built.call("net/minecraft/Same", "of", side(built, "B")));
		assertEquals(3, built.call("net/minecraft/Wider", "of", side(built, "C")));
	}

	/** A constant of the cooked enum. */
	private static Object side(Built built, String name) throws Exception {
		return built.shared().loadClass("net.minecraft.Side").getField(name).get(null);
	}

	@Test
	void whatCannotBeGivenIsLeftOutWithAReason() throws Exception {
		Built built = built().add("net/minecraft/Missing", """
				package net.minecraft;
				public class Missing {
				+	public static int field;
					public static int read() {
				-		return 0;
				+		return field;
					}
				}
				""").add("net/minecraft/Shape", """
				package net.minecraft;
				public abstract class Shape {
				-	public abstract int sides();
				+	public int sides() { return 0; }
				}
				""").generate(folder);

		assertEquals(List.of("net/minecraft/Missing#read()I unresolved", "net/minecraft/Shape#sides()I abstract-in-game"), built.leftOut());
		assertTrue(built.result.recipes().isEmpty());
	}

	/** The body comes with the added members, as a mod's class may count on it whichever hooks are loaded. */
	@Test
	void aMethodTheGameOnlyDeclaresGetsThePlatformsBody() throws Exception {
		Built built = built().add("net/minecraft/Loader", """
				package net.minecraft;
				public interface Loader {
					static Loader make(String end) {
				-		return name -> name + end;
				+		return (name, start) -> start + name + end;
					}
				-	String load(String name);
				+	default String load(String name) {
				+		return this.load(name, "<");
				+	}
				+	String load(String name, String start);
					static String use() { return make(">").load("a"); }
				}
				""").add("net/minecraft/Shape", """
				package net.minecraft;
				public abstract class Shape {
				-	public abstract int sides();
				+	public int sides() {
				+		return 7;
				+	}
					public static int use() { return new Shape() { public int sides() { return 3; } }.sides(); }
				}
				""").build(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals("<a>", built.call("net/minecraft/Loader", "use"));
		assertEquals(3, built.call("net/minecraft/Shape", "use"));
		MethodNode sides = built.cooked("net/minecraft/Shape").methods.stream().filter(method -> method.name.equals("sides")).findFirst().orElseThrow();
		assertEquals(Opcodes.ACC_PUBLIC, sides.access);
	}

	@Test
	void rulesKeepMethodsAndSendCallsElsewhere() throws Exception {
		String source = """
				package net.minecraft;
				public class Ruled {
					public static int kept(int a) {
				-		return a + 1;
				+		return a + 2;
					}
					public static int sent(int a) {
				-		return a;
				+		return Math.max(a, 3);
					}
				}
				""";
		Built built = built().add("net/minecraft/Ruled", source).rules("""
				# what stays
				game net/minecraft/Ruled#kept(I)I
				redirect [26.1-26.9] java/lang/Math.max(II)I net/neoforged/Hook.larger
				game [1.0-2.0] net/minecraft/Ruled#gone()V
				""").generate(folder);

		assertEquals(List.of("sent(I)I changed"), built.listed("net/minecraft/Ruled"));
		assertEquals(List.of("net/minecraft/Ruled#kept(I)I game-rule"), built.leftOut());
		assertEquals(100, built.call("net/minecraft/Ruled", "sent", 1));
		assertEquals(2, built.call("net/minecraft/Ruled", "kept", 1));

		IllegalStateException stale = assertThrows(IllegalStateException.class,
				() -> built().add("net/minecraft/Ruled", source).rules("game net/minecraft/Ruled#gone()V").generate(folder.resolve("stale")));
		assertTrue(stale.getMessage().contains("gone()V"));
	}

	@Test
	void aRuleBringsBackAVariableAndAnotherAsksForAHook() throws Exception {
		String source = """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Hurt {
					public static float hurt(float damage) {
				+		damage = Hook.larger(3, 4) + damage;
						if (damage < 0) {
							damage = 0;
						}
				-		float original = damage;
						String item = item();
						float left = damage - item.length();
				-		return left > 0 ? left : original;
				+		return left > 0 ? left : -1;
					}
					static String item() { return "item"; }
				}
				""";
		String method = "net/minecraft/Hurt#hurt(F)F";
		Built built = built().add("net/minecraft/Hurt", source).rules("variable " + method + " original\nalways " + method).generate(folder);

		assertEquals(101F, built.call("net/minecraft/Hurt", "hurt", 5F));
		assertEquals(List.of(Map.of("method", "hurt(F)F", "kind", "changed", "required", true)), required(built));
		MethodNode hurt = built.cooked("net/minecraft/Hurt").methods.stream().filter(one -> one.name.equals("hurt")).findFirst().orElseThrow();
		LocalVariableNode original = hurt.localVariables.stream().filter(one -> one.name.equals("original")).findFirst().orElseThrow();
		List<AbstractInsnNode> code = Recipe.code(hurt);
		int from = 0;
		while (hurt.instructions.indexOf(code.get(from)) < hurt.instructions.indexOf(original.start)) from++;
		assertEquals(Opcodes.INVOKESTATIC, code.get(from).getOpcode());
		assertEquals(original.index, ((VarInsnNode) code.get(from - 1)).var);
		assertEquals(0, ((VarInsnNode) code.get(from - 2)).var);
		// The damage stays where the argument was, so that a mixin gets what it is now.
		assertEquals(Set.of(0, original.index), code.stream().filter(VarInsnNode.class::isInstance).filter(one -> one.getOpcode() == Opcodes.FSTORE)
				.map(one -> ((VarInsnNode) one).var).filter(slot -> slot <= original.index).collect(Collectors.toSet()));

		for (String[] wrong : new String[][] {{"variable " + method + " gone", "has no variable gone"}, {"variable " + method + " left", "isn't a copy"},
				{"always net/minecraft/Hurt#item()Ljava/lang/String;", "item()Ljava/lang/String;"}, {"variable net/minecraft/Hurt#gone()V a", "gone()V a"}}) {
			IllegalStateException failed = assertThrows(IllegalStateException.class,
					() -> built().add("net/minecraft/Hurt", source).rules(wrong[0]).generate(folder.resolve(Integer.toHexString(wrong[0].hashCode()))));
			String message = failed.getMessage() + " " + failed.getCause();
			assertTrue(message.contains(wrong[1]), message);
		}
	}

	/** A mixin of Fabric API's needs the game's call, and those of the platform's mods need the platform's. */
	@Test
	void aRuleMakesBothCallsWhereThePlatformReplacesOne() throws Exception {
		String source = """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Sender {
					final int id;
					public Sender(int id) { this.id = id; }
					public static String send(long access) {
				-		return "to " + new Sender(4).buffer(access);
				+		return "to " + new Sender(4).buffer(access, Hook.twice(3));
					}
					String buffer(long access) { return "game " + id + access; }
				+	String buffer(long access, int type) { return "platform " + id + access + type; }
				}
				""";
		String joined = """
				package net.neoforged;
				public class Joined {
					public static String join(String game, String platform) { return game + ", " + platform; }
				}
				""";
		String method = "net/minecraft/Sender#send(J)Ljava/lang/String;";
		String call = "net/minecraft/Sender.buffer(JI)Ljava/lang/String;";
		String rule = "both " + method + " " + call + " net/neoforged/Joined.join";
		Built built = built().add("net/minecraft/Sender", source).library("net/neoforged/Joined", joined)
				.member("net/minecraft/Sender", "buffer(JI)Ljava/lang/String;").rules(rule).generate(folder);

		assertEquals("to game 45, platform 456", built.call("net/minecraft/Sender", "send", 5L));

		for (String[] wrong : new String[][] {{rule.replace("send(J)", "gone(J)"), "gone(J)"}, {rule.replace("buffer(JI)", "buffer(J)"), "buffer(J)"},
				{rule.replace("buffer(JI)", "other(JI)"), "other(JI)"}}) {
			IllegalStateException failed = assertThrows(IllegalStateException.class, () -> built().add("net/minecraft/Sender", source)
					.library("net/neoforged/Joined", joined).member("net/minecraft/Sender", "buffer(JI)Ljava/lang/String;").rules(wrong[0])
					.generate(folder.resolve(Integer.toHexString(wrong[0].hashCode()))));
			String message = failed.getMessage() + " " + failed.getCause();
			assertTrue(message.contains(wrong[1]), message);
		}
	}

	private static List<?> required(Built built) {
		return ((List<?>) built.result.listing().get("classes")).stream().flatMap(one -> ((List<?>) ((Map<?, ?>) one).get("methods")).stream())
				.filter(one -> ((Map<?, ?>) one).containsKey("required")).toList();
	}

	@Test
	void numberedAccessorsAreTheGamesOrWhatTheyDo() throws Exception {
		Built built = built().add("net/minecraft/Outer", """
				package net.minecraft;
				public class Outer {
					int value = 7;
				-	static int access$000(Outer outer) { return outer.value; }
				+	static int access$100(Outer outer) { return outer.value; }
				+	static int access$200(Outer outer) { return outer.value * 3; }
					public static class Inner {
						public static int same(Outer outer) {
				-			return access$000(outer);
				+			return access$100(outer) + 1;
						}
						public static int other(Outer outer) {
				-			return 0;
				+			return access$200(outer);
						}
					}
				}
				""").generate(folder);

		assertEquals(List.of("net/minecraft/Outer.access$000"), accessors(built, "same(Lnet/minecraft/Outer;)I"));
		// The game has no method with the other one's code, so its caller does it itself.
		assertEquals(List.of(), accessors(built, "other(Lnet/minecraft/Outer;)I"));
	}

	/** The accessors a method of the cooked nested class calls. */
	private static List<String> accessors(Built built, String method) {
		MethodNode cooked = built.cooked("net/minecraft/Outer$Inner").methods.stream().filter(one -> (one.name + one.desc).equals(method))
				.findFirst().orElseThrow();
		return calls(Recipe.code(cooked)).stream().filter(call -> call.contains("access")).toList();
	}

	@Test
	void librariesAreTakenToBeWhatTheCodeNeedsOfThem() throws Exception {
		// The verifier's message names the method first and the types last, however long that makes it.
		String name = "run" + "WithANameThatGoesOn".repeat(20);
		Built built = new Built().library("lib/Boom", """
				package lib;
				public class Boom extends Exception {
				}
				""").add("net/neoforged/Hook", """
				package net.neoforged;
				public class Hook {
					public static void risky() throws lib.Boom { throw new lib.Boom(); }
					public static int report(Exception e) { return 3; }
				}
				""").add("net/minecraft/Guarded", """
				package net.minecraft;
				public class Guarded {
					public static int %s() {
				-		return 1;
				+		try {
				+			net.neoforged.Hook.risky();
				+			return 2;
				+		} catch (lib.Boom e) {
				+			return net.neoforged.Hook.report(e);
				+		}
					}
				}
				""".formatted(name)).generate(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals(3, built.call("net/minecraft/Guarded", name));
	}

	@Test
	void whatANestedClassNewlyCapturesBecomesItsField() throws Exception {
		Built built = built().add("net/minecraft/Captures", """
				package net.minecraft;
				public class Captures {
					public static Object of(String first, String second) {
						return new Object() {
							@Override
							public String toString() {
				-				return first;
				+				return first + second;
							}
						};
					}
				}
				""").generate(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals("ab", built.call("net/minecraft/Captures", "of", "a", "b").toString());
	}

	@Test
	void whatThePlatformMadeWiderGetsTweaks() throws Exception {
		Built built = built().add("net/minecraft/Secret", """
				package net.minecraft;
				public class Secret {
				-	private static int hidden() { return 4; }
				+	public static int hidden() { return 4; }
				}
				""").add("net/minecraft/Reader", """
				package net.minecraft;
				public class Reader {
					public static int read() {
				-		return 0;
				+		return Secret.hidden();
					}
				}
				""").clientOnly("net/minecraft/Reader").generate(folder);

		List<?> tweaks = (List<?>) built.result.listing().get("tweaks");
		assertTrue(tweaks.stream().anyMatch(line -> line.toString().contains("hidden")), tweaks.toString());
		Map<?, ?> entry = (Map<?, ?>) ((List<?>) built.result.listing().get("classes")).get(0);
		assertEquals("net/minecraft/Reader", entry.get("class"));
		assertEquals("client", entry.get("side"));
	}

	/** Mixin runs the first values of a mixin's fields after the last such call, so there has to be none but the superclass's. */
	@Test
	void furtherObjectsOfAClassAreMadeOutsideItsConstructor() throws Exception {
		Built built = built().add("net/minecraft/Pack", """
				package net.minecraft;
				import java.util.*;
				public class Pack {
					private final String name;
					private final Object lock = new Object();
				+	private final List<Pack> children = new ArrayList<>();
				+	private Pack(String name, long size, List<String> children) {
				+		for (String child : children) {
				+			Pack made = new Pack(size > 0 ? child + size : new Object() == null ? "" : child, size - 1, List.of());
				+			this.children.add(made);
				+		}
				+		this.name = name;
				+	}
					public Pack(String name) {
				-		this.name = name;
				+		this(name, 5, List.of("a", "b"));
					}
					public String toString() {
				-		return name;
				+		return name + children;
					}
					public static String make() { return new Pack("one").toString(); }
				}
				""").build(folder);

		assertEquals("one[a5[], b5[]]", built.call("net/minecraft/Pack", "make"));
		for (MethodNode method : built.cooked("net/minecraft/Pack").methods) {
			if (!method.name.equals("<init>")) continue;
			assertEquals(method.desc.equals("(Ljava/lang/String;)V") ? 1 : 2, Recipe.code(method).stream()
					.filter(insn -> insn instanceof MethodInsnNode call && call.name.equals("<init>")
							&& Set.of("net/minecraft/Pack", "java/lang/Object").contains(call.owner)).count(), method.desc);
		}
	}

	/** Mixin asks for a variable's name at each frame, and a mixin that takes one by it fails where the name comes later. */
	@Test
	void aVariableHasItsNameFromWhereItIsStored() throws Exception {
		Built built = built().add("net/minecraft/Reload", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Reload {
					public static int reload(int start) {
				+		for (int i = 0; i < 2; i++) start = Hook.larger(start, i);
						int result = start * 3;
				+		for (int i = 0; i < 2; i++) start = Hook.larger(start, i);
						return use(result) + start;
					}
					static int use(int value) { return value; }
				}
				""").generate(folder);

		assertEquals(400, built.call("net/minecraft/Reload", "reload", 5));
		MethodNode reload = built.cooked("net/minecraft/Reload").methods.stream().filter(one -> one.name.equals("reload")).findFirst().orElseThrow();
		LocalVariableNode result = reload.localVariables.stream().filter(one -> one.name.equals("result")).findFirst().orElseThrow();
		List<AbstractInsnNode> before = Recipe.code(reload).stream()
				.filter(insn -> reload.instructions.indexOf(insn) < reload.instructions.indexOf(result.start)).toList();
		assertEquals(Opcodes.ISTORE, before.get(before.size() - 1).getOpcode());
		assertEquals(result.index, ((VarInsnNode) before.get(before.size() - 1)).var);
		LocalVariableNode start = reload.localVariables.stream().filter(one -> one.name.equals("start")).findFirst().orElseThrow();
		assertTrue(reload.instructions.indexOf(start.start) < reload.instructions.indexOf(Recipe.code(reload).get(0)));
	}

	/** javac's frames name every variable in scope, and Mixin takes what is there from them. */
	@Test
	void framesKeepAVariableThatIsReadNoMore() throws Exception {
		Built built = built().add("net/minecraft/Kept", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Kept {
					public static int run(int a) {
						int kept = a * 3;
						int result = kept + 1;
				-		if (a > 0) result++;
				+		if (a > 0) result = Hook.twice(result);
						return result;
					}
				}
				""").generate(folder);

		assertEquals(32, built.call("net/minecraft/Kept", "run", 5));
		assertEquals(List.of("[I, I, I]"), frames(built.cooked("net/minecraft/Kept"), "run"));
	}

	/**
	 * The game gives blocks' variables one slot; where the platform has both in scope, one of them needs another.
	 * The call that only the platform has makes the method a hook: variables in other slots alone are no difference.
	 */
	@Test
	void variablesThatOneFrameHasDoNotShareASlot() throws Exception {
		Built built = built().add("net/minecraft/Shared", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Shared {
					public static int run(int a) {
				-		{
						int first = a + 1;
						Hook.twice(first);
				-		}
				-		{
						int second = a + 2;
						a += Hook.twice(second);
				-		}
						if (a > 0) Hook.seen();
				+		Hook.seen();
						return a;
					}
				}
				""").generate(folder);

		assertEquals(7, built.call("net/minecraft/Shared", "run", 1));
		List<String> frames = frames(built.cooked("net/minecraft/Shared"), "run");
		assertEquals(1, frames.size());
		assertEquals(3, frames.get(0).split("I", -1).length - 1, frames.get(0));
	}

	/**
	 * A long takes the slot after its own too, which the game may give another block's variable.
	 * The call that only the platform has makes the method a hook: variables in other slots alone are no difference.
	 */
	@Test
	void aWideVariableDoesNotOverwriteOneThatAFrameHas() throws Exception {
		Built built = built().add("net/minecraft/Wide", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Wide {
					public static int run(int a) {
				-		{
						int first = a + 1;
						int second = a + 2;
						Hook.twice(first + second);
				-		}
				-		{
						long wide = a + 3;
						a += Hook.twice((int) wide);
				-		}
						if (a > 0) Hook.seen();
				+		Hook.seen();
						return a;
					}
				}
				""").generate(folder);

		assertEquals(9, built.call("net/minecraft/Wide", "run", 1));
		List<String> frames = frames(built.cooked("net/minecraft/Wide"), "run");
		assertEquals(3, frames.get(0).split("I", -1).length - 1, frames.get(0));
		assertTrue(frames.get(0).contains(String.valueOf(Opcodes.LONG)), frames.get(0));
	}

	private static List<String> frames(ClassNode type, String method) {
		MethodNode found = type.methods.stream().filter(one -> one.name.equals(method)).findFirst().orElseThrow();
		return Arrays.stream(found.instructions.toArray()).filter(FrameNode.class::isInstance)
				.map(frame -> ((FrameNode) frame).local.stream().map(value -> value == Opcodes.INTEGER ? "I" : String.valueOf(value)).toList().toString())
				.toList();
	}

	@Test
	void variablesStayClearOfTheParametersOfAWiderMethod() throws Exception {
		Built built = built().add("net/minecraft/Sums", """
				package net.minecraft;
				public class Sums {
					public static int sum(int[] values) {
						long total = 0;
						for (int value : values) {
							total += value * 3 + value / 2 + (value ^ 5) - (value & 7);
						}
						return (int) total;
					}
				+	public static int wider(Object first, Object second, Object third, int[] values) {
				+		long total = 0;
				+		for (int value : values) {
				+			total += value * 3 + value / 2 + (value ^ 5) - (value & 7);
				+		}
				+		return (int) total + third.hashCode() * 0 + 1;
				+	}
				}
				""").generate(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals((int) built.call("net/minecraft/Sums", "sum", new int[] {4, 9}) + 1,
				built.call("net/minecraft/Sums", "wider", null, null, "", new int[] {4, 9}));
	}

	@Test
	void codeCopiedInAnotherOrderLeavesTheVariablesWhole() throws Exception {
		Built built = built().add("net/minecraft/Order", """
				package net.minecraft;
				public class Order {
					public static final java.util.List<Object> SEEN = new java.util.ArrayList<>();
					static void number(int value) { SEEN.add(value); }
					public static void run(int a) {
						if (a > 0) {
							int twice = a * 2;
				-			number(twice * 3 + 7 - (twice & 1));
				+			SEEN.add("text");
				+			SEEN.size();
							number(5);
				-			SEEN.add("text");
				-			SEEN.size();
				+			number(twice * 3 + 7 - (twice & 1));
						}
						number(99);
					}
				}
				""").generate(folder);

		assertEquals(List.of(), built.leftOut());
		built.call("net/minecraft/Order", "run", 2);
		assertEquals(List.of("text", 5, 19, 99), built.shared().loadClass("net.minecraft.Order").getField("SEEN").get(null));
	}

	@Test
	void theHandlersOfABlockAreNoCode() throws Exception {
		StringBuilder returns = new StringBuilder();
		for (int i = 1; i <= 9; i++) returns.append("			if (a == ").append(i).append(") return ").append(i * 11).append(";\n");
		Built built = built().add("net/minecraft/Leaves", """
				package net.minecraft;
				public class Leaves {
					public static int left;
					public static int of(int a) {
						try {
				""" + returns + """
				+			net.neoforged.Hook.seen();
							return 0;
						} finally {
							left++;
						}
					}
				}
				""").generate(folder);

		assertEquals(List.of(), built.leftOut());
		assertEquals(33, built.call("net/minecraft/Leaves", "of", 3));
	}

	@Test
	void theSameGameGivesTheSameFilesAndOldOnesGo() throws Exception {
		String source = """
				package net.minecraft;
				public class Twice {
					public static int of(int a) {
				-		return a;
				+		return net.neoforged.Hook.twice(a);
					}
				}
				""";
		Built first = built().add("net/minecraft/Twice", source).generate(folder.resolve("first"));
		Built second = built().add("net/minecraft/Twice", source).generate(folder.resolve("second"));
		assertArrayEquals(first.result.recipes().get("net/minecraft/Twice"), second.result.recipes().get("net/minecraft/Twice"));
		assertEquals(first.result.listing().toString(), second.result.listing().toString());

		Path out = folder.resolve("out");
		Path stale = out.resolve("recipes/net/minecraft/Stale.recipe");
		Files.createDirectories(stale.getParent());
		Files.write(stale, new byte[1]);
		Hooks.write(out, first.result);
		assertFalse(Files.exists(stale));
		assertArrayEquals(first.result.recipes().get("net/minecraft/Twice"), Files.readAllBytes(out.resolve("recipes/net/minecraft/Twice.recipe")));
		assertTrue(Files.readString(out.resolve(Hooks.LISTING)).contains("\"of(I)I\""));
	}
}
