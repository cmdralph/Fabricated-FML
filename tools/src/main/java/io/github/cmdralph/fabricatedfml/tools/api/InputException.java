package io.github.cmdralph.fabricatedfml.tools.api;

/** An argument or an input file that can't be used; the message says which and why. */
final class InputException extends Exception {
	InputException(String message) {
		super(message);
	}

	InputException(String message, Throwable cause) {
		super(message, cause);
	}
}
