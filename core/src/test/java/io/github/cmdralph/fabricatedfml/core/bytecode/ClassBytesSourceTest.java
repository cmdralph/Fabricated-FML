package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ClassBytesSourceTest {
	private final List<String> asked = new ArrayList<>();
	private final ClassBytesSource memo = ((ClassBytesSource) name -> {
		asked.add(name);
		return name.startsWith("there") ? new byte[] { 1 } : null;
	}).memoised();

	@Test
	void whatWasReadIsNotReadAgain() throws IOException {
		for (int i = 0; i < 2; i++) {
			assertArrayEquals(new byte[] { 1 }, memo.read("there/A"));
			assertNull(memo.read("gone/A"));
		}
		assertEquals(List.of("there/A", "gone/A"), asked);
	}

	/** A mod can name any number of classes that are nowhere, and what is kept here outlives the check of that mod. */
	@Test
	void namesOfMissingClassesAreNotKeptWithoutEnd() throws IOException {
		for (int i = 0; i < 4000; i++) memo.read("gone/" + i + "x".repeat(8000));
		asked.clear();
		String last = "gone/" + 3999 + "x".repeat(8000);
		memo.read(last);
		memo.read("there/A");
		memo.read("there/A");
		assertEquals(List.of(last, "there/A"), asked);
	}
}
