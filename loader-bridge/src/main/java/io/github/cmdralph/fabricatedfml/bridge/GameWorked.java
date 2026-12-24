package io.github.cmdralph.fabricatedfml.bridge;

/**
 * What waits for the game to have worked with what the launch gave it: that it was closed or the server stopped as usual, not
 * by a crash, and that no mod failed before.
 */
public final class GameWorked {
	private static Runnable waiting;

	private GameWorked() {
	}

	static synchronized void then(Runnable step) {
		waiting = step;
	}

	/** A mod failed as it was loaded: the game goes on, and what the launch gave it may be why. */
	static synchronized void failed() {
		waiting = null;
	}

	/** Does what waits, once. */
	public static synchronized void note() {
		Runnable step = waiting;
		waiting = null;
		if (step != null) step.run();
	}
}
