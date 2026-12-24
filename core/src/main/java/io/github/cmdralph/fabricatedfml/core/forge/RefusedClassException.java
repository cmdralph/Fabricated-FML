package io.github.cmdralph.fabricatedfml.core.forge;

/** A class that Forge fails to load, or one that can't be changed: the message says which and why. */
public final class RefusedClassException extends Exception {
	private static final long serialVersionUID = 1L;

	RefusedClassException(String message) {
		super(message);
	}

	RefusedClassException(String message, Throwable cause) {
		super(message, cause);
	}
}
