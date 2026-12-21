package io.github.cmdralph.fabricatedfml.tools;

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
				""").add("net/minecraft/t/Action", """
				package net.minecraft.t;
				public interface Action {
				+	int LIMIT = Base.seed();
				+	default int twice(int a) {
				+		return a * 2;
				+	}
					void run();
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
				""");
	}
}
