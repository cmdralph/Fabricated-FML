package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

	/** A source that has the classes of the names that start with "there", and says so without reading one. */
	private final List<String> looked = new ArrayList<>();
	private final ClassBytesSource listed = new ClassBytesSource() {
		@Override
		public byte[] read(String name) {
			asked.add(name);
			return name.startsWith("there") ? new byte[] { 1 } : null;
		}

		@Override
		public boolean contains(String name) throws IOException {
			looked.add(name);
			if (name.startsWith("broken") && looked.size() == 1) throw new IOException("can't tell");
			return name.startsWith("there");
		}
	}.memoised();

	@Test
	void whetherAClassIsThereIsAskedOnce() throws IOException {
		for (int i = 0; i < 2; i++) {
			assertTrue(listed.contains("there/A"));
			assertFalse(listed.contains("gone/A"));
		}
		assertEquals(List.of("there/A", "gone/A"), looked);
		assertEquals(List.of(), asked);
		// One that is nowhere isn't read either; one that is there is.
		assertNull(listed.read("gone/A"));
		assertArrayEquals(new byte[] { 1 }, listed.read("there/A"));
		assertEquals(List.of("there/A"), asked);
	}

	@Test
	void aLookThatFailedIsTriedAgain() throws IOException {
		assertThrows(IOException.class, () -> listed.contains("broken/A"));
		assertFalse(listed.contains("broken/A"));
		assertEquals(List.of("broken/A", "broken/A"), looked);
	}

	@Test
	void namesLookedForAreNotKeptWithoutEndEither() throws IOException {
		for (int i = 0; i < 4000; i++) listed.contains("gone/" + i + "x".repeat(8000));
		looked.clear();
		String last = "gone/" + 3999 + "x".repeat(8000);
		listed.contains(last);
		assertEquals(List.of(last), looked);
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
