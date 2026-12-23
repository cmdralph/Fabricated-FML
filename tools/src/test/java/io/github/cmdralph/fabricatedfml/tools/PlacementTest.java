package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/**
 * Where first values go in the game's methods. The game writes what it does into a log, so running it shows the order.
 */
class PlacementTest {
	private static final String TRACE = "net/minecraft/t/Trace";

	private static Fixtures fixtures;
	private static AddedMembers.Result result;
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		fixtures = game();
		Map<String, byte[]> vanilla = fixtures.vanilla();
		Map<String, byte[]> patched = fixtures.patched();
		// Every method stays the game's, so that no hook can give a field its value and the reason for leaving it out is listed.
		result = AddedMembers.take(new Platform(vanilla, vanilla.keySet(), patched, Fixtures.platformJar(patched, "", "{}"),
				fixtures.patches(temp), method -> true), Set.of());
	}

	@Test
	void putsAValueWhereThePlatformHasItBetweenTheGamesStatements() {
		Applied game = new Applied(result, fixtures);
		game.make("net/minecraft/t/Ordered");
		assertEquals("abcdef", log(game));
	}

	@Test
	void runsTheValueForWhateverJumpsToItsPlace() {
		Applied game = new Applied(result, fixtures);
		assertEquals("x", Applied.get(game.game("net/minecraft/t/Branch"), "added"));
		assertEquals("xb", log(game), "the game's condition is false, and the value is not part of what it guards");
	}

	@Test
	void isNotMisledByAConstantThatOtherCodeHasToo() {
		Applied game = new Applied(result, fixtures);
		assertEquals(true, Applied.get(game.game("net/minecraft/t/Flags"), "debugged"));
		assertEquals(false, Applied.get(game.game("net/minecraft/t/Flags"), "attached"));
	}

	@Test
	void putsAValueRightAfterTheCallWhereTheConstructorsDiffer() {
		Applied game = new Applied(result, fixtures);
		Object moved = game.make("net/minecraft/t/Moved");
		assertEquals("h", Applied.get(moved, "kept"));
		assertEquals("hg", log(game), "before anything the game's own constructor does");
	}

	@Test
	void leavesOutValuesOfAStaticInitialiserThatHaveNoPlaceInTheGames() {
		assertDetail("Wrapped#added:Ljava/lang/String;", "the game's static initialiser has no place for it");
		assertDetail("Merged#added:Ljava/lang/String;", "the game's static initialiser has no place for it");
		Applied game = new Applied(result, fixtures);
		assertNull(result.recipes().get("net/minecraft/t/Wrapped"), "nothing else of it is added");
		game.game("net/minecraft/t/Wrapped");
		assertEquals("", log(game));
	}

	@Test
	void leavesOutValuesThatWouldFindTheObjectUnready() {
		assertDetail("Late#length:I", "it reads name, which <init>()V sets later");
		assertDetail("Calls#length:I", "it calls size before ()V has set the object up");
		assertDetail("Shifted#first:I", "it needs a parameter that <init>(I)V has changed by then");
	}

	@Test
	void leavesOutAValueThatReadsAnAddedFieldWhichIsSetOnlyAfterIt() {
		assertDetail("Cascade#early:Ljava/lang/String;", "its value reads late, which is set only later");
		assertEquals("l", Applied.get(new Applied(result, fixtures).game("net/minecraft/t/Cascade"), "late"));
	}

	private static String log(Applied game) {
		return Applied.get(game.game(TRACE), "LOG").toString();
	}

	private static void assertDetail(String member, String detail) {
		Map<?, ?> left = ((List<?>) result.listing().get("left-out")).stream().map(entry -> (Map<?, ?>) entry)
				.filter(entry -> entry.get("key").equals("net/minecraft/t/" + member)).findFirst()
				.orElseThrow(() -> new AssertionError(member + " is not left out"));
		assertEquals("needs-initialiser", left.get("reason"));
		assertTrue(left.get("detail").toString().contains(detail + "; a rule keeps "), left.get("detail").toString());
	}

	private static Fixtures game() {
		return new Fixtures().add(TRACE, """
				package net.minecraft.t;
				public class Trace {
					public static final StringBuilder LOG = new StringBuilder();
					public static String mark(String text) { LOG.append(text); return text; }
					public static boolean on() { return true; }
					public static boolean off() { return false; }
					public static void take(String first, String second) {}
				}
				""").add("net/minecraft/t/Ordered", """
				package net.minecraft.t;
				public class Ordered {
					public static final String FIRST = Trace.mark("a");
				+	public static final String SECOND = Trace.mark("b");
					public static final String THIRD = Trace.mark("c");
					public final String one = Trace.mark("d");
				+	public final String two = Trace.mark("e");
					public final String three = Trace.mark("f");
				}
				""").add("net/minecraft/t/Branch", """
				package net.minecraft.t;
				public class Branch {
					static {
						if (Trace.off()) Trace.mark("a");
					}
				+	public static final String added = Trace.mark("x");
					public static final String LAST = Trace.mark("b");
				}
				""").add("net/minecraft/t/Flags", """
				package net.minecraft.t;
				public class Flags {
					public static boolean checked;
					public static boolean inIde;
					public static boolean attached;
					public static final char[] ILLEGAL;
				+	public static boolean debugged;
				+	public static boolean last;
					static {
						checked = true;
				+		inIde = !Trace.on();
				+		debugged = Trace.on();
						attached = false;
						ILLEGAL = new char[] {'/'};
				+		last = Trace.on();
					}
				}
				""").add("net/minecraft/t/Moved", """
				package net.minecraft.t;
				public class Moved {
				+	public String kept = Trace.mark("h");
					public int count;
				-	public Moved() {
				-		count = Trace.mark("g").length();
				-	}
				+	public Moved() {
				+		this(0);
				+	}
				+	public Moved(int start) {
				+		count = Trace.mark("g").length() + start;
				+	}
				}
				""").add("net/minecraft/t/Wrapped", """
				package net.minecraft.t;
				public class Wrapped {
				+	public static String added;
					static {
				-		if (Trace.off()) {
				+		{
							Trace.mark("a");
				+			added = Trace.mark("x");
							Trace.mark("b");
						}
					}
				}
				""").add("net/minecraft/t/Merged", """
				package net.minecraft.t;
				public class Merged {
				+	public static String added;
					static {
				-		Trace.take(Trace.mark("a"), Trace.mark("b"));
				+		String first = Trace.mark("a");
				+		added = Trace.mark("x");
				+		Trace.take(first, Trace.mark("b"));
					}
				}
				""").add("net/minecraft/t/Late", """
				package net.minecraft.t;
				public class Late {
				+	public int length;
					public String name;

				-	public Late() {
				-		name = "n";
				-	}
				+	public Late() {
				+		this(0);
				+		length = name.length();
				+	}
				+	public Late(int unused) {
				+		name = "n";
				+		length = 1;
				+	}
				}
				""").add("net/minecraft/t/Calls", """
				package net.minecraft.t;
				public class Calls {
				+	public int length;
					public int size() { return 3; }

				-	public Calls() {}
				+	public Calls() {
				+		this(0);
				+		length = size();
				+	}
				+	public Calls(int unused) {
				+		length = 1;
				+	}
				}
				""").add("net/minecraft/t/Shifted", """
				package net.minecraft.t;
				public class Shifted {
					public int count;
				+	public int first;

					public Shifted(int a) {
				-		a++;
						count = 1;
				+		first = a;
					}
				}
				""").add("net/minecraft/t/Cascade", """
				package net.minecraft.t;
				public class Cascade {
				+	public static final String early = String.valueOf((Object) Cascade.late);
				+	public static final String late = Trace.mark("l");
				}
				""");
	}
}
