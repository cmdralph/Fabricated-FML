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
		// A world is opened, and another one, and the game is closed.
		GameWorked.note();
		GameWorked.note();
		assertEquals(1, done[0]);
	}
}
