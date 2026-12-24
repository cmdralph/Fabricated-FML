package io.github.cmdralph.fabricatedfml.bridge;

/**
 * What waits for the game to have worked with what the launch gave it: that a world was loaded or the game was closed as
 * usual, not by a crash.
 */
public final class GameWorked {
	private static Runnable waiting;

	private GameWorked() {
	}

	static synchronized void then(Runnable step) {
		waiting = step;
	}

	/** Does what waits, once. */
	public static synchronized void note() {
		Runnable step = waiting;
		waiting = null;
		if (step != null) step.run();
	}
}
