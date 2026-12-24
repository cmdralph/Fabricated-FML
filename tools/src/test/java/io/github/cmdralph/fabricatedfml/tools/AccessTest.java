package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** Members of vanilla's that the platform's source patches made wider, without an access transformer saying so. */
class AccessTest {
	private static final String A = "net/minecraft/a/";
	private static final String B = "net/minecraft/b/";
	private static final String FAR = B + "Far";

	private static Platform platform;
	private static Listing listing;
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		Fixtures game = game();
		Map<String, byte[]> vanilla = game.vanilla();
		Map<String, byte[]> patched = game.patched();
		// Every method stays the game's, so that no hook can give a field its value and the reason for leaving it out is listed.
		platform = new Platform(vanilla, vanilla.keySet(), patched, Fixtures.platformJar(patched, "", "{}"), game.patches(temp), method -> true);
		listing = new Listing(AddedMembers.take(platform, Set.of()));
	}

	private static Fixtures game() {
		return new Fixtures().add(A + "Sheet", """
				package net.minecraft.a;
				public class Sheet {
				-	private final Strip strip = new Strip();
				+	final Strip strip = new Strip();

				-	private static class Strip {
				+	static class Strip {
				-		private int frame() { return 1; }
				+		int frame() { return 1; }
					}
				}
				""").add(A + "Icon", """
				package net.minecraft.a;
				public class Icon {
				+	public int pixel(Sheet sheet) { return sheet.strip.frame(); }
				+
				+	public int twice(Sheet sheet) { return pixel(sheet) * 2; }
				}
				""").add(A + "Hidden", """
				package net.minecraft.a;
				-class Hidden {
				+public class Hidden {
					public static int count() { return 1; }
				}
				""").add(A + "Shut", """
				package net.minecraft.a;
				-class Shut {
				+public class Shut {
				}
				""").add(A + "Typed", """
				package net.minecraft.a;
				-class Typed {
				+public class Typed {
				}
				""").add(A + "Base", """
				package net.minecraft.a;
				public class Base {
					protected int same;
				-	protected int raised;
				+	public int raised;
				-	private int opened;
				+	protected int opened;

					public Base() {}

				-	protected Base(int size) {}
				+	public Base(int size) {}
				}
				""").add(A + "Counter", """
				package net.minecraft.a;
				public class Counter {
				-	public final int total;
				+	public int total;
					public final int fixed;
				-	private int gone;

					public Counter() {
						total = 0;
						fixed = 0;
					}
				}
				""").add(A + "Values", """
				package net.minecraft.a;
				public class Values {
				-	private int extra;
				+	public int extra;
				-	private int unused;
				+	public int unused;

				-	private static int first() { return 1; }
				+	public static int first() { return 1; }

				-	private static int second() { return 2; }
				+	public static int second() { return 2; }
				}
				""").add("net/outside/Locked", """
				package net.outside;
				-class Locked {
				+public class Locked {
					public static int get() { return 1; }
				}
				""").add(A + "Nest", """
				package net.minecraft.a;
				public class Nest {
					private int secret;
				+
				+	public Object peek() {
				+		return new Object() {
				+			@Override
				+			public String toString() { return "" + secret; }
				+		};
				+	}
				}
				""").add(B + "Child", """
				package net.minecraft.b;
				public class Child extends net.minecraft.a.Base {
				+	public int usesSame() { return same; }
				+
				+	public int usesOpened() { return opened; }
				+
				+	public int usesRaised(net.minecraft.a.Base other) { return other.raised; }
				}
				""").add(FAR, """
				package net.minecraft.b;
				public class Far {
				+	public int started = net.minecraft.a.Values.first();
				+	public int late = Integer.parseInt("1") > 0 ? 1 : 2;

					public Far() {}

				+	public Far(long size) {
				+		this();
				+		int ignored = net.minecraft.a.Values.second();
				+	}
				+
				+	public int count() { return net.minecraft.a.Hidden.count(); }
				+
				+	public Object shut() {
				+		return new net.minecraft.a.Shut() {};
				+	}
				+
				+	public java.util.function.Function<net.minecraft.a.Typed, String> text() {
				+		return typed -> "typed";
				+	}
				+
				+	public Object made() { return new net.minecraft.a.Base(1); }
				+
				+	public void bump(net.minecraft.a.Counter counter) { counter.total = 1; }
				+
				+	public int lost(net.minecraft.a.Values values) { return values.unused + late; }
				+
				+	public int locked() { return net.outside.Locked.get(); }
				+
				+	public int throughLocked() { return locked(); }
				+
				+	public Object bad() { return new Bad(); }
				+
				+	public static class Extra {
				+		public int read(net.minecraft.a.Values values) { return values.extra; }
				+	}
				+
				+	public static class Bad {
				+		public int read() { return net.outside.Locked.get(); }
				+	}
				}
				""");
	}

	@Test
	void opensWhatThePatchedGameMadeWider() {
		assertTrue(listing.methods().containsAll(List.of(A + "Icon#pixel(Lnet/minecraft/a/Sheet;)I", A + "Icon#twice(Lnet/minecraft/a/Sheet;)I")),
				listing.methods().toString());
		assertTrue(listing.tweaks().contains("accessible field " + A + "Sheet strip L" + A + "Sheet$Strip;"), listing.tweaks().toString());
		assertTrue(listing.tweaks().contains("accessible method " + A + "Sheet$Strip frame ()I"), listing.tweaks().toString());
		assertTrue(listing.tweaks().contains("extendable method " + A + "Sheet$Strip frame ()I"), "as NeoForge leaves it");
	}

	@Test
	void opensExactlyWhatTheTakenCodeCannotReach() {
		assertEquals(List.of(
				"accessible class " + A + "Hidden",
				"accessible class " + A + "Shut",
				"accessible class " + A + "Typed",
				"accessible field " + A + "Base opened I",
				"accessible field " + A + "Base raised I",
				"accessible field " + A + "Values extra I",
				"accessible field " + A + "Values unused I",
				"accessible method " + A + "Base <init> (I)V",
				"accessible method " + A + "Hidden <init> ()V",
				"accessible method " + A + "Shut <init> ()V",
				"accessible method " + A + "Typed <init> ()V",
				"accessible method " + A + "Values first ()I",
				"accessible method " + A + "Values second ()I"),
				platform.tweaks().write("official").lines().skip(1).map(line -> line.replace('\t', ' ')).sorted().toList(), "what the patches open");
		assertEquals(List.of(
				"accessible field " + A + "Sheet strip L" + A + "Sheet$Strip;",
				"accessible method " + A + "Sheet$Strip frame ()I",
				"extendable method " + A + "Sheet$Strip frame ()I",
				"mutable field " + A + "Counter total I"), listing.tweaks(), "what the taken code needs besides");
		assertEquals(4, ((Map<?, ?>) listing.result().listing().get("totals")).get("tweaks"));
	}

	@Test
	void takesWhatCanBeReachedThen() {
		assertTrue(listing.methods().containsAll(List.of(A + "Nest#peek()Ljava/lang/Object;", B + "Child#usesSame()I", B + "Child#usesOpened()I",
				FAR + "#count()I", FAR + "#shut()Ljava/lang/Object;", FAR + "#text()Ljava/util/function/Function;", FAR + "#made()Ljava/lang/Object;",
				FAR + "#bump(Lnet/minecraft/a/Counter;)V")), listing.methods().toString());
		assertEquals(List.of(FAR + "#<init>(J)V"), listing.constructors());
		assertTrue(listing.result().classes().containsKey(FAR + "$Extra"));
	}

	@Test
	void leavesOutWhatNoClassTweakerCanOpenAndWhatNeedsThat() {
		assertEquals("inaccessible", listing.reason(FAR + "#locked()I"));
		assertEquals("unresolved", listing.reason(FAR + "#throughLocked()I"));
		assertEquals("inaccessible", listing.reason(FAR + "$Bad"));
		assertFalse(listing.result().classes().containsKey(FAR + "$Bad"));
		assertEquals("unresolved", listing.reason(FAR + "#bad()Ljava/lang/Object;"));
		assertEquals("unresolved", listing.reason(FAR + "#lost(Lnet/minecraft/a/Values;)I"), "so nothing is opened for it");
	}

	@Test
	void refusesToWriteAFinalFieldThePatchedGameKeptFinalAndToReadWhatItDropped() {
		Access access = new Access(platform, platform.atRuntime(Set.of(), Map.of()));
		assertNotNull(access.refusal(access.target(FAR), List.of(put("fixed")), Set.of()));
		assertNull(access.refusal(access.target(A + "Counter"), List.of(put("fixed")), Set.of()), "its own constructor may");
		assertNotNull(access.refusal(access.target(FAR), List.of(get("gone")), Set.of()));
		assertTrue(access.open.isEmpty());
	}

	private static MethodNode put(String field) {
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		method.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, A + "Counter", field, "I"));
		return method;
	}

	private static MethodNode get(String field) {
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "read", "()V", null, null);
		method.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, A + "Counter", field, "I"));
		return method;
	}
}
