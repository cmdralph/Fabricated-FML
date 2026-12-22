package io.github.cmdralph.fabricatedfml.neoforge;

/** Stands for a data pack entry whose conditions aren't met. */
public final class SkippedEntry extends RuntimeException {
	public static final SkippedEntry INSTANCE = new SkippedEntry();

	private SkippedEntry() {
		super("The conditions of the entry aren't met", null, false, false);
	}
}
