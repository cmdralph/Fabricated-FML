package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.Json;

class CoverageTest {
	private static final String THING = "net/minecraft/t/Thing";

	private static Fixtures game() {
		return new Fixtures().add("net/neoforged/t/Hooks", """
				package net.neoforged.t;
				public class Hooks {
					public static int hook(int a) { return a; }
				}
				""").add(THING, """
				package net.minecraft.t;
				-public class Thing {
				+public class Thing implements Cloneable {
				-	private int count;
				+	public int count;
				+	public int extra;

					public Object first() {
						return new Object() {};
					}

				+	public Object inserted() {
				+		return new Object() {
				+			int own;
				+		};
				+	}
				+
					public Object changed() {
				-		return new Object() {};
				+		return new Runnable() {
				+			public void run() {}
				+		};
					}

					public Object second() {
						return new Runnable() {
							public void run() {}
						};
					}

					public Runnable lambdas(int a) {
						return () -> count += a;
					}

					public int hooked(int a) {
				-		return a + 1;
				+		return net.neoforged.t.Hooks.hook(a) + 1;
					}

					public int same(int a) {
				-		if (a > 0) {
				-			return 1;
				-		}
				-		return 2;
				+		return a > 0 ? 1 : 2;
					}

					public int different(int a) {
				-		return a + 2;
				+		return a + 3;
					}
				}
				""").add("net/minecraft/t/Gone", """
				package net.minecraft.t;
				-public class Gone {}
				""").add("net/minecraft/t/Fresh", """
				package net.minecraft.t;
				+public class Fresh {}
				""");
	}

	private static Coverage.Result compare() {
		return Coverage.compare(game().vanilla(), game().patched());
	}

	private static List<String> keys(Coverage.Result result, Change.Kind kind) {
		return result.changes().stream().filter(change -> change.kind() == kind).map(Change::key).toList();
	}

	@Test
	void listsEveryDifference() {
		Coverage.Result result = compare();
		// The anonymous class of changed() is compared with vanilla's although it extends something else now.
		assertEquals(List.of(THING, THING + "$2"), keys(result, Change.Kind.INTERFACE_ADDED));
		assertEquals(List.of(THING + "#extra:I"), keys(result, Change.Kind.FIELD_ADDED));
		assertEquals(List.of(THING + "#count:I"), keys(result, Change.Kind.FIELD_ACCESS));
		assertEquals(List.of(THING + "#inserted()Ljava/lang/Object;", THING + "$2#run()V"), keys(result, Change.Kind.METHOD_ADDED));
		assertEquals(List.of("net/minecraft/t/Fresh", THING + "$2_added"), keys(result, Change.Kind.CLASS_ADDED));
		assertEquals(List.of("net/minecraft/t/Gone"), keys(result, Change.Kind.CLASS_REMOVED));
		assertEquals(List.of(THING + "#different(I)I", THING + "#hooked(I)I"), keys(result, Change.Kind.METHOD_CODE));
		assertEquals(List.of("net/neoforged/t/Hooks.hook(I)I"), result.changes().stream()
				.filter(change -> change.key().endsWith("hooked(I)I")).findFirst().orElseThrow().hooks());
	}

	@Test
	void setsApartWhatOnlyRecompilingChanged() {
		Coverage.Result unpatched = Coverage.markRecompiled(compare(), name -> false);
		assertEquals(List.of(THING + "#different(I)I"), keys(unpatched, Change.Kind.METHOD_RECOMPILED));
		assertEquals(List.of(THING + "#hooked(I)I"), keys(unpatched, Change.Kind.METHOD_CODE), "a hook is never the compiler's");
		assertEquals(compare(), Coverage.markRecompiled(compare(), THING::equals));
	}

	@Test
	void writesTheSameReportEveryTime() {
		assertEquals(Json.write(Coverage.json(compare()), true), Json.write(Coverage.json(compare()), true));
		String markdown = CoverageSummary.toMarkdown(compare());
		assertTrue(markdown.contains("| method-code | 2 |"), markdown);
		assertTrue(markdown.contains("| net/minecraft/t | 2 | 2 | 1 |"), markdown);
	}
}
