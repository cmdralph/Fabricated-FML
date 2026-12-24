package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;

/** A game that a build of Forge 1.20.1 can't be made from, with why. */
public final class GameException extends IOException {
	private static final long serialVersionUID = 1L;

	GameException(String message) {
		super(message);
	}

	GameException(String message, Throwable cause) {
		super(message, cause);
	}
}
