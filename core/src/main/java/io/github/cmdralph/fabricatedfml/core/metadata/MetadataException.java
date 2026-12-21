package io.github.cmdralph.fabricatedfml.core.metadata;

/** A mod's metadata can't be used; the message is meant for the player. */
public final class MetadataException extends Exception {
	private static final long serialVersionUID = 1L;

	public MetadataException(String message) {
		super(message);
	}

	public MetadataException(String message, Throwable cause) {
		super(message, cause);
	}
}
