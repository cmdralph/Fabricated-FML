package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;

class PatchTextTest {
	private static PatchText patch(String marked) {
		return PatchText.parse(Fixtures.patch(marked));
	}

	@Test
	void seesAMethodOnlyWhenDeclarationAndBodyAreAdded() {
		PatchText text = patch("""
				class A {
				+	/** A comment with a { brace. */
				+	@Deprecated
				+	public <T> void whole(final java.util.List<? extends T> list, String... rest) {
				+		log("} {");
				+		helper(list);
				+	}
					public void extracted() {
						vanilla();
				+	}
				+
				+	public void partial() {
						vanilla();
					}
				+	abstract int declared(int[] values, Map.Entry<K, V> entry, T value);
				}
				""");
		assertTrue(text.writesMethod("whole", "(Ljava/util/List;[Ljava/lang/String;)V"));
		assertTrue(text.writesMethod("declared", "([ILjava/util/Map$Entry;Ljava/lang/Object;)I"));
		assertFalse(text.writesMethod("partial", "()V"));
		assertFalse(text.writesMethod("extracted", "()V"));
		assertFalse(text.writesMethod("whole", "(Ljava/util/List;)V"), "the parameters differ");
		assertFalse(text.writesMethod("helper", "(Ljava/util/List;)V"), "a call is no declaration");
		assertFalse(text.writesMethod("log", "(Ljava/lang/String;)V"));
	}

	@Test
	void allowsForTheDiffPlacingABlockOneBraceOff() {
		PatchText slid = PatchText.parse("""
				@@ -1,4 +1,8 @@
				 class A {
				     void vanilla() {
				+    }
				+
				+    void added() {
				+        work();
				     }
				 }
				""");
		assertTrue(slid.writesMethod("added", "()V"));
		PatchText rotated = PatchText.parse("""
				@@ -1,4 +1,11 @@
				     void vanilla() {
				         vanillaWork();
				+        // more
				+    }
				+
				+    void added() {
				+        if (x) {
				+            work();
				+        }
				     }
				""");
		assertTrue(rotated.writesMethod("added", "()V"));
		assertFalse(rotated.writesMethod("vanilla", "()V"));
	}

	@Test
	void seesAddedFieldsClassesAndAssignments() {
		PatchText text = patch("""
				class A {
				+	private final Map<String, Integer> counts = new HashMap<>();
				+	public int first, second;
					private int vanilla;
				+	static class Added {
				+		int inside;
				+	}
					static class Vanilla {
				+		void more() {}
					}
					A() {
				+		this.vanilla = 2;
				+		if (second == 3) {}
					}
				}
				""");
		assertTrue(text.writesField("counts"));
		assertTrue(text.writesField("second"));
		assertFalse(text.writesField("vanilla"), "it is assigned, not declared");
		assertTrue(text.writesClass("Added"));
		assertFalse(text.writesClass("Vanilla"));
		assertTrue(text.assigns("vanilla"));
		assertTrue(text.assigns("counts"));
		assertFalse(text.assigns("second"), "a comparison gives no value");
	}

	@Test
	void seesAConstructorOnlyWhenTheSourceWritesOne() {
		PatchText text = patch("""
				-record Kind(int a) {
				+record Kind(int a, int b) {
				+	Kind(int a) {
				+		this(a, 0);
				+	}
					Object copy() {
				+		return new Kind(a, b);
					}
				}
				""");
		assertEquals("Kind(int a) {\n\t\tthis(a, 0);\n\t}", text.constructor("Kind", new Type[] {Type.INT_TYPE}));
		assertNull(text.constructor("Kind", new Type[] {Type.INT_TYPE, Type.INT_TYPE}), "a record's header and a new object are none");
	}

	@Test
	void writesNothingWithoutAPatch() {
		PatchText none = PatchText.parse("");
		assertFalse(none.writesMethod("any", "()V"));
		assertFalse(none.writesField("any"));
	}
}
