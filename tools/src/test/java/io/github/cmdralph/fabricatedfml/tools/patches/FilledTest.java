package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Members and hooks made together: what one of them needs from the other, run in the cooked game. */
class FilledTest {
	private static final String TANK = "net/minecraft/f/Tank";
	private static final String HELP = "net/minecraft/f/Help";
	/** A method that needs a field only the constructor can fill, which a rule can keep the game's. */
	private static final String HELPER = """
			package net.minecraft.f;
			public class Help {
			+	public int total;
			+
				public Help() {
			+		for (int i = 0; i < 3; i++) total += i;
				}
			+
			+	public int extra() {
			+		return total;
			+	}
			}
			""";

	@TempDir
	Path folder;

	private static Built tank() {
		return new Built().add(TANK, """
				package net.minecraft.f;
				public class Tank {
				+	private int capacity;
					public int size;

					public Tank(int size) {
						this.size = size;
				+		int total = 0;
				+		for (int i = 0; i <= size; i++) total += i;
				+		this.capacity = total;
					}

					public Tank() {
						this(3);
					}

				+	public int capacity() {
				+		return capacity;
				+	}
				+
				+	public static int of(int size) {
				+		return new Tank(size).capacity();
				+	}
				+
				+	public static int usual() {
				+		return new Tank().capacity();
				+	}
				}
				""");
	}

	@Test
	void aFieldWhoseValueCantBePutInByItselfGetsItFromTheConstructorsHook() throws Exception {
		Built built = tank().build(folder);
		assertEquals(Map.of(TANK + "#capacity:I", List.of(TANK + "#<init>(I)V")), filled(built, TANK));
		assertTrue(required(built, TANK).equals(List.of("<init>(I)V")), required(built, TANK)::toString);
		assertEquals(10, built.call(TANK, "of", 4));
		assertEquals(6, built.call(TANK, "usual"));
	}

	@Test
	void aConstructorARuleKeepsLeavesTheFieldOutWithWhatNeedsIt() throws Exception {
		Built built = tank().rules("game " + TANK + "#<init>(I)V").build(folder);
		assertEquals(Map.of(), filled(built, TANK));
		assertTrue(memberDetail(built, TANK + "#capacity:I").contains("a rule keeps " + TANK + "#<init>(I)V the game's"));
		assertTrue(memberDetail(built, TANK + "#capacity()I").contains("first, " + TANK + "#capacity:I is left out"),
				memberDetail(built, TANK + "#capacity()I"));
		assertEquals(List.of(), required(built, TANK));
		assertEquals(3, built.cooked(TANK).fields.size() + 2);
	}

	@Test
	void aFieldOurOwnCodeAddsIsNotFilled() throws Exception {
		Built built = tank().byHand(TANK, "capacity:I").build(folder);
		assertEquals(Map.of(), filled(built, TANK));
		assertEquals(List.of(), required(built, TANK));
	}

	@Test
	void aConstructorThatHasToFillAndCantBeWrittenFailsTheBuild() {
		Built built = tank().add(HELP, HELPER).add("net/minecraft/f/Uses", """
				package net.minecraft.f;
				public class Uses {
				+	public int held;

					public Uses() {
				+		this.held = new Help().extra();
					}
				}
				""").rules("game " + HELP + "#<init>()V");
		IllegalStateException failed = assertThrows(IllegalStateException.class, () -> built.build(folder));
		assertTrue(failed.getMessage().contains("net/minecraft/f/Uses#<init>()V"), failed.getMessage());
		assertTrue(failed.getMessage().contains(HELP + ".extra()I"), failed.getMessage());
	}

	@Test
	void fieldsOfAnotherTypeOfAnInterfaceAndWithTheGamesCodeAreFilled() throws Exception {
		Built built = new Built().add("net/minecraft/f/Names", """
				package net.minecraft.f;
				public class Names {
				-	private Object held;
				+	private String held;

					public Names() {
				-		this.held = "a";
				+		this.held = "b".concat("c");
					}

					public String read() {
				-		return String.valueOf(held);
				+		return held;
					}

				+	public static String told() {
				+		return new Names().read();
				+	}
				}
				""").add("net/minecraft/f/Listed", """
				package net.minecraft.f;
				public interface Listed {
				+	java.util.List<String> NAMES = java.util.List.of("listed");
				+
				+	static String first() {
				+		return NAMES.get(0);
				+	}
				}
				""").add("net/minecraft/f/Coded", """
				package net.minecraft.f;
				public class Coded {
				-	public static final String CODE = "a"
				+	public static final String VANILLA_CODE = "a"
							.concat("b")
							.concat("c");
				+	public static final String CODE = VANILLA_CODE.toUpperCase(java.util.Locale.ROOT);

				+	public static String both() {
				+		return VANILLA_CODE + CODE;
				+	}
				}
				""").build(folder);
		assertEquals("bc", built.call("net/minecraft/f/Names", "told"));
		assertEquals("listed", built.call("net/minecraft/f/Listed", "first"));
		assertEquals("abcABC", built.call("net/minecraft/f/Coded", "both"));
		assertEquals(Map.of("net/minecraft/f/Coded#VANILLA_CODE:Ljava/lang/String;", List.of("net/minecraft/f/Coded#<clinit>()V")),
				filled(built, "net/minecraft/f/Coded").entrySet().stream().filter(one -> one.getKey().toString().contains("VANILLA"))
						.collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
	}

	private static final String POOL = "net/minecraft/f/Pool";

	private static Built pool() {
		return new Built().add(POOL, """
				package net.minecraft.f;
				public class Pool {
				+	private final String name;
					private final int size;

				-	private Pool(int size) {
				+	private Pool(int size, String name) {
						this.size = size;
				+		this.name = name;
					}

					public static Pool build() {
				-		return new Pool(1);
				+		return new Pool(1, "built");
					}

					public static java.util.function.IntFunction<Pool> maker() {
				-		return size -> new Pool(size);
				+		return size -> new Pool(size, "made");
					}

				+	public String name() {
				+		return name;
				+	}
				}
				""");
	}

	@Test
	void whereAConstructorTakesOtherParametersWhatCallsItHasToBeThePlatforms() throws Exception {
		Built built = pool().build(folder);
		assertEquals(List.of("build()L" + POOL + ";", "maker()Ljava/util/function/IntFunction;"), required(built, POOL));
		Class<?> pool = built.shared().loadClass(POOL.replace('/', '.'));
		assertEquals("built", Built.invoke(pool, built.call(POOL, "build"), "name"));
		Object made = ((IntFunction<?>) built.call(POOL, "maker")).apply(2);
		assertEquals("made", Built.invoke(pool, made, "name"));
	}

	@Test
	void aCallerARuleKeepsLeavesTheFieldOfSuchAConstructorOut() throws Exception {
		Built built = pool().rules("game " + POOL + "#build()L" + POOL + ";").build(folder);
		assertEquals(Map.of(), filled(built, POOL));
		assertTrue(memberDetail(built, POOL + "#name:Ljava/lang/String;").contains("a rule keeps " + POOL + "#build()"));
		assertEquals(List.of(), required(built, POOL));
	}

	@Test
	void aConstructorNothingCallsAndThePlatformDoesntHaveLeavesTheFieldOut() throws Exception {
		Built built = new Built().add(POOL, """
				package net.minecraft.f;
				public class Pool {
				+	public String name;

				-	public Pool(int size) {
				+	public Pool(int size, String name) {
				+		this.name = name;
					}
				}
				""").build(folder);
		assertEquals(Map.of(), filled(built, POOL));
		assertTrue(memberDetail(built, POOL + "#name:Ljava/lang/String;").contains("nothing in the game calls that one"));
	}

	private static final String HEAD = "net/minecraft/f/Head";

	private static Built head() {
		return new Built().add("net/neoforged/p/Part", """
				package net.neoforged.p;
				public class Part<T> extends net.minecraft.f.Thing {
					public final T owner;

					public Part(T owner) {
						super("part");
						this.owner = owner;
					}
				}
				""").add("net/minecraft/f/Thing", """
				package net.minecraft.f;
				public class Thing {
					public final String name;

					public Thing(String name) {
						this.name = name;
					}
				}
				""").add(HEAD, """
				package net.minecraft.f;
				-public class Head extends Thing {
				+public class Head extends net.neoforged.p.Part<String> {
					public final String label;

					public Head(String label) {
				-		super("head");
				+		super(label + "!");
						this.label = label;
					}

					public static String read() {
				-		return new Head("x").name;
				+		Head head = new Head("x");
				+		net.neoforged.p.Part<String> part = head;
				+		return part.owner + part.name + head.label;
					}
				}
				""");
	}

	@Test
	void aSuperclassWithOtherArgumentsGoesInWithTheConstructorsHooks() throws Exception {
		Built built = head().build(folder);
		assertEquals("net/neoforged/p/Part", entry(built, HEAD).get("superclass"));
		assertEquals(List.of("<init>(Ljava/lang/String;)V"), required(built, HEAD));
		assertEquals("net/neoforged/p/Part", built.cooked(HEAD).superName);
		assertEquals("x!partx", built.call(HEAD, "read"));
	}

	@Test
	void aConstructorARuleKeepsKeepsTheSuperclass() throws Exception {
		Built built = head().rules("game " + HEAD + "#<init>(Ljava/lang/String;)V").build(folder);
		assertFalse(built.taken.listing().toString().contains("superclass="));
		assertEquals("net/minecraft/f/Thing", built.cooked(HEAD).superName);
		assertEquals("head", built.call(HEAD, "read"));
	}

	@Test
	void membersAreVerifiedUnderTheNewSuperclass() throws Exception {
		Built built = new Built().add("net/neoforged/p/Holder", """
				package net.neoforged.p;
				public class Holder {
					private int stored;

					public int stored() {
						return stored;
					}

					public void store(int value) {
						stored = value;
					}
				}
				""").add("net/minecraft/f/Box", """
				package net.minecraft.f;
				-public class Box {
				+public class Box extends net.neoforged.p.Holder {
				+	@Override
				+	public void store(int value) {
				+		super.store(value + 1);
				+	}
				+
				+	public static int round(int value) {
				+		Box box = new Box();
				+		box.store(value);
				+		return box.stored();
				+	}
				}
				""").build(folder);
		assertTrue(entry(built, "net/minecraft/f/Box").get("methods").toString().contains("store(I)V"));
		assertEquals(2, built.call("net/minecraft/f/Box", "round", 1));
	}

	@Test
	void anAddedConstructorBringsTheClassesItUses() throws Exception {
		Built built = new Built().add("net/minecraft/f/Colour", """
				package net.minecraft.f;
				public enum Colour {
					RED, GREEN
				}
				""").add("net/minecraft/f/Shown", """
				package net.minecraft.f;
				public class Shown {
				+	public Object mark;

					public Shown() {}
				+
				+	public Shown(Colour colour) {
				+		switch (colour) {
				+			case GREEN -> mark = "green";
				+			default -> mark = new Object() {
				+				@Override
				+				public String toString() {
				+					return "red";
				+				}
				+			};
				+		}
				+	}
				+
				+	public static String show() {
				+		return new Shown(Colour.RED).mark.toString() + new Shown(Colour.GREEN).mark;
				+	}
				}
				""").build(folder);
		assertEquals("redgreen", built.call("net/minecraft/f/Shown", "show"));
		assertEquals(2, built.taken.classes().size());
	}

	@Test
	void membersAndHooksThatNeedEachOtherBothComeIn() throws Exception {
		Built built = loop().add(HELP, HELPER).build(folder);
		assertEquals(9, built.call("net/minecraft/f/Loop", "go", 3));
		assertTrue(built.listed("net/minecraft/f/Loop").contains("partial(I)I added"), built.listed("net/minecraft/f/Loop")::toString);
		assertTrue(entry(built, "net/minecraft/f/Loop").get("methods").toString().contains("top(I)I"));
	}

	@Test
	void whatIsLeftOutSaysWhatItGoesBackTo() throws Exception {
		Built built = loop().add(HELP, HELPER).rules("game " + HELP + "#<init>()V").build(folder);
		String first = "first, " + HELP + "#total:I is left out: ";
		assertTrue(memberDetail(built, "net/minecraft/f/Loop#top(I)I").contains(first), memberDetail(built, "net/minecraft/f/Loop#top(I)I"));
		assertTrue(built.detail("net/minecraft/f/Loop#split(I)I").contains(first), built.detail("net/minecraft/f/Loop#split(I)I"));
	}

	/** A method only a hook can bring, which an added method calls and which calls another. */
	private static Built loop() {
		return new Built().add("net/minecraft/f/Loop", """
				package net.minecraft.f;
				public class Loop {
					public int split(int a) {
				+		return partial(a);
				+	}
				+
				+	public int partial(int a) {
						int b = a * 2;
				-		return b;
				+		return b + extra();
					}
				+
				+	public int extra() {
				+		return new Help().extra();
				+	}
				+
				+	public int top(int a) {
				+		return partial(a);
				+	}
				+
				+	public static int go(int a) {
				+		return new Loop().top(a);
				+	}
				}
				""");
	}

	@Test
	void aVariableThePlatformsNestedClassKeepsIsFilledByItsConstructor() throws Exception {
		Built built = new Built().add("net/minecraft/f/Outer", """
				package net.minecraft.f;
				public class Outer {
					public int base = 2;

					public java.util.function.Supplier<Object> make() {
						return new java.util.function.Supplier<Object>() {
							public Object get() {
								return "g";
							}
				+
				+			@Override
				+			public String toString() {
				+				return "o" + base;
				+			}
						};
					}
				}
				""").build(folder);
		assertEquals(List.of("<init>(Lnet/minecraft/f/Outer;)V"), required(built, "net/minecraft/f/Outer$1"));
		Object outer = built.make("net/minecraft/f/Outer");
		Object made = Built.invoke(outer.getClass(), outer, "make");
		assertEquals("o2", made.toString());
		assertEquals("g", ((Supplier<?>) made).get());
	}

	/** The listing of members' entry for a class. */
	private static Map<?, ?> entry(Built built, String type) {
		return ((List<?>) built.taken.listing().get("classes")).stream().map(one -> (Map<?, ?>) one).filter(one -> one.get("target").equals(type))
				.findFirst().orElseThrow();
	}

	private static Map<?, ?> filled(Built built, String type) {
		return ((List<?>) built.taken.listing().get("classes")).stream().map(one -> (Map<?, ?>) one).filter(one -> one.get("target").equals(type))
				.map(one -> one.get("filled") instanceof Map<?, ?> map ? map : Map.of()).findFirst().orElse(Map.of());
	}

	private static String memberDetail(Built built, String key) {
		return ((List<?>) built.taken.listing().get("left-out")).stream().map(one -> (Map<?, ?>) one).filter(one -> one.get("key").equals(key))
				.map(one -> String.valueOf(one.get("detail"))).findFirst().orElseThrow();
	}

	/** The methods of a class that the listing of hooks says have to be there, sorted. */
	private static List<String> required(Built built, String type) {
		return ((List<?>) built.result.listing().get("classes")).stream().map(one -> (Map<?, ?>) one).filter(one -> one.get("class").equals(type))
				.flatMap(one -> ((List<?>) one.get("methods")).stream()).map(one -> (Map<?, ?>) one)
				.filter(one -> Boolean.TRUE.equals(one.get("required"))).map(one -> (String) one.get("method")).sorted().toList();
	}
}
