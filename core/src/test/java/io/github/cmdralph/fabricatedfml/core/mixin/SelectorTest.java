package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class SelectorTest {
	private static Selector parse(String text) {
		return Selector.parse(text, false);
	}

	private static boolean matches(String selector, String owner, String name, String desc) {
		return parse(selector).matches(owner, name, desc, false, new Budget());
	}

	@Test
	void readsOwnerNameAndDescriptorInEveryForm() {
		for (String written : new String[] {"La/B;run(I)V", "a.B.run(I)V", "a/B.run(I)V", " La/B; run (I) V"}) {
			Selector selector = parse(written);
			assertEquals("a/B", selector.owner(), written);
			assertEquals("run", selector.name(), written);
			assertEquals("(I)V", selector.desc(), written);
		}
		assertEquals("I", parse("La/B;count:I").desc());
		assertEquals("a/B", parse("a/B").owner());
		assertNull(parse("a/B").name());
	}

	@Test
	void aNameStartingWithLIsNotTakenForAnOwner() {
		Selector selector = parse("Lambda(Ljava/lang/String;)V");
		assertNull(selector.owner());
		assertEquals("Lambda", selector.name());
	}

	@Test
	void quantifiers() {
		assertEquals(1, parse("run").max());
		assertEquals(Integer.MAX_VALUE, Selector.parse("run", true).max());
		assertEquals(Integer.MAX_VALUE, parse("run*").max());
		assertEquals(0, parse("run*").min());
		assertEquals(1, parse("run+").min());
		assertEquals(3, parse("run{3}").min());
		assertEquals(3, parse("run{3}").max());
		assertEquals(2, parse("run{2,}(I)V").min());
		assertEquals(Integer.MAX_VALUE, parse("run{2,}").max());
		assertEquals(4, parse("run{,4}").max());
		assertNull(parse("*").name());
		assertNull(parse("run{x}"));
		assertNull(parse("run}"));
	}

	@Test
	void matchesWhatIsWritten() {
		assertTrue(matches("run", "a/B", "run", "()V"));
		assertTrue(matches("run()", "a/B", "run", "()I"));
		assertFalse(matches("run(I)V", "a/B", "run", "()V"));
		assertFalse(matches("La/C;run", "a/B", "run", "()V"));
		assertFalse(matches("Run", "a/B", "run", "()V"));
		assertTrue(parse("Run").matches("a/B", "run", "()V", true, new Budget()));
	}

	@Test
	void regularExpressions() {
		assertTrue(matches("/^ru/", "a/B", "run", "()V"));
		assertTrue(matches("owner=/B$/ name=/u/ desc=/V$/", "a/B", "run", "()V"));
		assertFalse(matches("name=/u/ desc=/I$/", "a/B", "run", "()V"));
		assertNull(parse("/(/"));
		assertNull(parse("/a/ /b/"));
	}

	@Test
	void givesUpOnAPatternThatBacktracksWithoutEnd() {
		Selector selector = parse("/(.*.*.*.*.*.*.*.*.*.*)*gone$/");
		assertTimeoutPreemptively(Duration.ofSeconds(30),
				() -> assertThrows(Budget.Exhausted.class,
						() -> selector.matches("a/B", "aVeryLongMethodName", "()V", false, new Budget())));
	}

	@Test
	void theBudgetBoundsManyPatternsTogether() {
		Budget budget = new Budget();
		budget.spend(50_000_000L);
		assertThrows(Budget.Exhausted.class, () -> parse("/run/").matches("a/B", "run", "()V", false, budget));
	}

	@Test
	void dynamicNestedAndOverlongOnesAreNotJudged() {
		assertNull(parse("@Desc(value = \"run\")"));
		assertNull(parse("run->lambda"));
		assertNull(parse("x".repeat(2_000)));
	}
}
