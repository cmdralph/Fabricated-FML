package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** A game with one case for each rule of what a mixin can be given. */
final class MembersGame {
	private static final String THING = "net/minecraft/t/Thing";
	private static final String LONG_BODY = """
			int b = a * 3;
			b += a ^ 5;
			b -= a << 2;
			b *= b + 1;
			return b % 97 + b / 89;
			""";

	private MembersGame() {
	}

	/**
	 * Takes the members of this game, with the patches written to the folder. Every method stays the game's, so that no hook
	 * can give a field its value: what can't be put in by itself is left out.
	 */
	static AddedMembers.Result take(Path patches, String... byHand) throws IOException, MetadataException {
		Fixtures game = fixtures();
		Map<String, byte[]> vanilla = game.vanilla();
		Map<String, byte[]> patched = game.patched();
		var server = new java.util.HashSet<>(vanilla.keySet());
		server.remove("net/minecraft/t/Screen.class");
		Platform platform = new Platform(vanilla, server, patched, Fixtures.platformJar(patched, "", "{}"), game.patches(patches), method -> true);
		return AddedMembers.take(platform, java.util.Set.of(byHand));
	}

	static Fixtures fixtures() {
		String added = LONG_BODY.strip().replace("\n", "\n+").replaceFirst("^", "+");
		return new Fixtures().add("net/neoforged/t/Holder", """
				package net.neoforged.t;
				public class Holder {
					public static void take(Holder holder) {}
				}
				""").add("net/minecraft/t/Base", """
				package net.minecraft.t;
				-public class Base {
				+public class Base extends net.neoforged.t.Holder {
				-	public final void done() {}
				+	public void done() {}
					public static int seed() { return 4; }
					public int weight() { return 1; }
				+
					public Base() {}
				+
				+	public Base(int seed) {}
				}
				""").add("net/neoforged/t/Picky", """
				package net.neoforged.t;
				public class Picky {
					public Picky(int limit) {}
					public static void take(Picky picky) {}
				}
				""").add("net/minecraft/t/Stuck", """
				package net.minecraft.t;
				-public class Stuck {
				+public class Stuck extends net.neoforged.t.Picky {
				-	public Stuck() {}
				+	public Stuck() { super(1); }
				+
				+	public void hold() {
				+		net.neoforged.t.Picky.take(this);
				+	}
				}
				""").add("net/minecraft/t/Colour", """
				package net.minecraft.t;
				public enum Colour {
					RED, GREEN, BLUE
				}
				""").add("net/minecraft/t/Shade", """
				package net.minecraft.t;
				public enum Shade {
					DARK
				}
				""").add(THING, """
				package net.minecraft.t;
				public class Thing extends Base {
					public int count;
				-	private Object retyped;
				+	private String retyped;
				+	public int plain;
				+	public java.util.List<String> names = new java.util.ArrayList<>();
				+	public static final java.util.Map<String, String> SHARED = new java.util.HashMap<>();
				+	public int seven = 7;
				+	public int computed = Base.seed();
				+	public String either = Base.seed() > 0 ? "a" : "b";

					public Thing() {}

				+	public Thing(int plain) {
				+		this.plain = plain;
				+	}

					public int vanillaLong(int a) {
				""" + LONG_BODY + """
					}

					public int vanillaSwitch(Colour colour) {
						switch (colour) {
							case BLUE: return 9;
							default: return 0;
						}
					}

					public int vanillaShade(Shade shade) {
						switch (shade) {
							case DARK: return 9;
							default: return 0;
						}
					}

				+	public Object early() {
				+		return new Thread() {
				+			@Override
				+			public void run() {}
				+		};
				+	}
				+
					public Object vanillaAnonymous() {
						return new Object() {
							int vanillas;
						};
					}

					public int split(int a) {
				+		return partial(a);
				+	}
				+
				+	public int partial(int a) {
						return a * 2;
					}

				+	public int renamed(int a) {
				""" + added + """

				+	}
				+
				+	public int added(int a) {
				+		return a + count + plain;
				+	}
				+
				+	public Runnable ticker() {
				+		return () -> count++;
				+	}
				+
				+	protected static int helper() {
				+		return 3;
				+	}
				+
				+	public final void sealed() {}
				+
				+	@Override
				+	public void done() {}
				+
				+	@Override
				+	public int weight() { return 2; }
				+
				+	@Override
				+	public String toString() { return "thing"; }
				+
				+	public Object anonymous() {
				+		return new Object() {
				+			@Override
				+			public String toString() {
				+				return "anonymous";
				+			}
				+		};
				+	}
				+
				+	public int pick(Colour colour) {
				+		switch (colour) {
				+			case RED: return 1;
				+			case GREEN: return 2;
				+			default: return 0;
				+		}
				+	}
				+
				+	public void check(int a) {
				+		assert a > 0;
				+	}
				+
				+	public Object serializable() {
				+		return (Runnable & java.io.Serializable) () -> {};
				+	}
				+
				+	public void hold() {
				+		net.neoforged.t.Holder.take(this);
				+	}
				+
				+	public static class Extra {
				+		public int pick(Colour colour) {
				+			switch (colour) {
				+				case GREEN: return 5;
				+				default: return 0;
				+			}
				+		}
				+	}
				}
				""").add("net/minecraft/t/Chain", """
				package net.minecraft.t;
				public class Chain {
				+	public java.util.List<String> items = new java.util.ArrayList<>();
				+	public int size;

				-	public Chain() {}
				+	public Chain() {
				+		this(0);
				+	}
				+
				+	public Chain(int size) {
				+		this.size = size;
				+	}
				}
				""").add("net/minecraft/t/Filled", """
				package net.minecraft.t;
				public class Filled {
				+	public static final java.util.List<String> KEY = new java.util.ArrayList<>();
				+	public static final java.util.List<String> USES_KEY = new java.util.ArrayList<>(KEY);
				+	public static final java.util.List<String> FILLED = new java.util.ArrayList<>();
				+	public java.util.List<String> held = new java.util.ArrayList<>();
				+	static {
				+		FILLED.add("a");
				+	}

				-	public Filled() {}
				+	public Filled() {
				+		this.held.addAll(FILLED);
				+	}
				}
				""").add("net/minecraft/t/Action", """
				package net.minecraft.t;
				public interface Action {
				+	int LIMIT = Base.seed();
				+	default int twice(int a) {
				+		return a * 2;
				+	}
					void run();
					default int once(int a) { return a; }
				}
				""").add("net/minecraft/t/Acting", """
				package net.minecraft.t;
				public class Acting implements Action {
					public void run() {}
				+
				+	@Override
				+	public int once(int a) { return 3; }
				}
				""").add("net/minecraft/t/Resting", """
				package net.minecraft.t;
				public class Resting extends Acting {
				+	@Override
				+	public int once(int a) { return 4; }
				}
				""").add("net/minecraft/t/Shape", """
				package net.minecraft.t;
				-public class Shape {
				+public abstract class Shape {
				+	public abstract int area();
				}
				""").add("net/minecraft/t/Screen", """
				package net.minecraft.t;
				-public class Screen {
				+public class Screen implements java.util.function.Supplier<String> {
				+	public static final int MARGIN = 8;
				+
				+	@Override
				+	public String get() {
				+		return "screen";
				+	}
				+
				+	public int width() {
				+		return 1;
				+	}
				}
				""").add("net/minecraft/t/Built", """
				package net.minecraft.t;
				public class Built extends Base {
					public int id;
				+	public String label = "none";
				+	public Colour colour = Colour.GREEN;
				+	public Runnable later;

					public Built(int id) {
						this.id = id;
					}

					public int mix(int a) {
				""" + LONG_BODY + """
					}

				+	public Built(int id, String label) {
				+		this.id = id;
				+		this.label = label;
				+	}
				+
				+	public Built(String label) {
				+		this(0, label);
				+		this.later = () -> {};
				+	}
				+
				+	public Built(long id) {
				+		this((int) id);
				+		this.later = () -> this.id++;
				+	}
				+
				+	public Built(boolean inner) {
				+		this(1);
				+		this.later = new Runnable() {
				+			@Override
				+			public void run() {}
				+		};
				+	}
				+
				+	public Built(char c) {
				+		this(c == 'a');
				+	}
				+
				+	public Built(short s) {
				+		this((char) s);
				+	}
				+
				+	public Built(net.neoforged.t.Holder holder) {
				+		this(2);
				+		net.neoforged.t.Holder.take(this);
				+	}
				+
				+	public Built(java.io.Serializable any) {
				+		this(3);
				+		this.later = (Runnable & java.io.Serializable) () -> {};
				+	}
				+
				+	public Built(int a, int b) {
				+		this(a);
				+		int c = b * 3;
				+		c += b ^ 5;
				+		c -= b << 2;
				+		c *= c + 1;
				+		id = c % 97 + c / 89;
				+	}
				}
				""").add("net/minecraft/t/Partial", """
				package net.minecraft.t;
				public class Partial {
					int id;

					public Partial() {}

				-	public Partial(Object other) {
				+	public Partial(Object other, int more) {
						this.id = 1;
					}
				}
				""").add("net/minecraft/t/Listed", """
				package net.minecraft.t;
				public class Listed {
					private final java.util.List<String> list = new java.util.ArrayList<>();
				+	public static Object UNSET = Integer.parseInt("1") > 0 ? "a" : "b";

					public Listed() {}

				+	public Listed(int size) {}
				}
				""").add("net/minecraft/t/Reads", """
				package net.minecraft.t;
				public class Reads {
				+	public Object from = Listed.UNSET;
				}
				""").add("net/minecraft/t/Swapped", """
				package net.minecraft.t;
				public class Swapped {
				+	public java.util.List<String> kept = new java.util.ArrayList<>();

				-	public Swapped(int a) {}
				+	public Swapped(int a, int b) {}
				}
				""").add("net/minecraft/t/Kind", """
				package net.minecraft.t;
				-public record Kind(long timeout, int flags) {
				+public record Kind(long timeout, int flags, boolean natural) {
				+	public Kind(long timeout, int flags) {
				+		this(timeout, flags, false);
				+	}
				+
					public boolean old() {
						return flags == 0;
					}
				}
				""").add("net/minecraft/t/Quad", """
				package net.minecraft.t;
				-public record Quad(int a) {
				+public record Quad(int a, String tag, java.util.List<String> names, int size, String derived) {
				+	public Quad(int a) {
				+		this(a, "none", new java.util.ArrayList<>(), java.util.List.of().size(), String.valueOf(a));
				+	}
				+
				+	@Override
				+	public String tag() {
				+		return tag == null ? "" : tag;
				+	}
				}
				""").add("net/minecraft/t/Odd", """
				package net.minecraft.t;
				-public record Odd(int a) {
				+public record Odd(int a, int twice) {
				+	public Odd(int a) {
				+		this(a, 0);
				+	}
				+
				-	public int doubled() {
				+	public int twice() {
						return 2;
					}
				}
				""").add("net/minecraft/t/Loose", """
				package net.minecraft.t;
				-public record Loose(int a) {
				+public record Loose(int a, Object extra) {
				+	public Loose() {
				+		this(0, null);
				+	}
				}
				""").add("net/minecraft/t/Named", """
				package net.minecraft.t;
				-public record Named(int a) {
				+public record Named(int a, String get) implements java.util.function.Supplier<String> {
				+	public Named(int a) {
				+		this(a, "name");
				+	}
				}
				""").add("net/minecraft/t/Copies", """
				package net.minecraft.t;
				public class Copies {
				+	public boolean hidden;

				-	public Copies() {}
				+	public Copies() {
				+		this(1);
				+	}
				+
				+	private Copies(int depth) {
				+		this.hidden = depth > 0;
				+		if (depth > 1) {
				+			Object child = new Copies();
				+		}
				+	}
				}
				""").add("net/minecraft/t/Stacked", """
				package net.minecraft.t;
				public class Stacked {
				+	public int life = 6000;
				+	public Object owner;

					public Stacked() {}

					public Stacked(int age) {
						this();
				+		this.life = age;
				+		this.owner = Integer.valueOf(age);
					}
				}
				""").add("net/minecraft/t/Given", """
				package net.minecraft.t;
				public class Given {
					private final String name;
				+	private final String shout;
				+	private final java.util.function.Supplier<String> later;
				+	public final Object holder = new java.util.concurrent.atomic.AtomicReference<>(this);
				+	public final Object seen;
				+	public final Object watcher = new Object() {
				+		public String toString() { return "watcher"; }
				+	};
				+	public String changed;
				+	public Object sometimes;

					public Given(long skipped, String name) {
						this.name = name;
				+		this.shout = name.concat("!").concat(this.name);
				+		this.seen = String.valueOf(this);
				+		this.later = () -> name;
				+		if (skipped > 0) this.sometimes = name;
				+		skipped = 1;
				+		this.changed = Long.toString(skipped);
					}

					public Given(String name) {
						this(0, name);
					}

					public String toString() { return "Given " + name; }
				+
				+	public String shout() { return shout + later.get(); }
				}
				""").add("net/minecraft/t/Retold", """
				package net.minecraft.t;
				public class Retold {
				+	public Object first;
				-	public Retold(java.util.List<String> names) {
				+	public Retold(java.util.List<Integer> numbers) {
				+		this.first = numbers.get(0);
					}
				}
				""").add("net/minecraft/t/Secrets", """
				package net.minecraft.t;
				public class Secrets {
				+	private final java.util.List<String> own = new java.util.ArrayList<>();
				+	final Object near = new Object();
				+	protected final Object kin = new Object();
				+	private static int tally;
				+
				+	private void quiet() {}

					public Secrets() {}
				}
				""").add("net/minecraft/t/Needs", """
				package net.minecraft.t;
				public class Needs {
				+	public int late = Integer.parseInt("1") > 0 ? 1 : 2;
					public java.util.function.Supplier<Object> make(Object seen) {
				-		return new java.util.function.Supplier<Object>() {
				-			public Object get() { return null; }
				+		Object extra = String.valueOf(seen);
				+		return new java.util.function.Supplier<Object>() {
				+			public Object get() { return null; }
				+			public Object captured() { return extra; }
						};
					}
				+
				+	public int direct() {
				+		return late;
				+	}
				+
				+	public int through() {
				+		return direct();
				+	}
				+
				+	public java.util.function.IntSupplier inside() {
				+		return new java.util.function.IntSupplier() {
				+			public int getAsInt() { return late; }
				+		};
				+	}
				+
				+	public java.util.function.IntSupplier kept() {
				+		int four = 4;
				+		return () -> four;
				+	}
				}
				""").add("net/minecraft/t/Tight", """
				package net.minecraft.t;
				-public record Tight(int a) {
				+public record Tight(int a, int extra) {
				}
				""");
	}
}
