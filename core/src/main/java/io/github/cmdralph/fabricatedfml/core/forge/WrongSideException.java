package io.github.cmdralph.fabricatedfml.core.forge;

/**
 * The class is marked as one of the other side, which is no fault of its jar. Forge never defines it: whoever asks for it
 * gets a {@code RuntimeException} with this message. So it is not to be defined here either.
 */
public final class WrongSideException extends Exception {
	private static final long serialVersionUID = 1L;

	WrongSideException(String message) {
		super(message);
	}
}
