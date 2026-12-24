package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GameWorkedTest {
	@Test
	void whatWaitsIsDoneOnce() {
		int[] done = {0};
		// A game without mods of the platform's has nothing waiting.
		GameWorked.note();
		GameWorked.then(() -> done[0]++);
		assertEquals(0, done[0]);
		GameWorked.note();
		GameWorked.note();
		assertEquals(1, done[0]);
	}

	/** The mod may have met a damaged file of the cache's, which the next launch has to look for. */
	@Test
	void aGameInWhichAModFailedDidNotWork() {
		int[] done = {0};
		GameWorked.then(() -> done[0]++);
		LateFailures.add("some_mod", "its class can't be read");
		GameWorked.note();
		assertEquals(0, done[0]);
	}
}
