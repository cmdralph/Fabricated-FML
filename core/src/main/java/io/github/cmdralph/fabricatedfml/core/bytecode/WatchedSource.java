package io.github.cmdralph.fabricatedfml.core.bytecode;

import java.io.IOException;

/**
 * Remembers that a read failed. Whoever looks a class up takes one that can't be read for one that isn't there, which is
 * right for a damaged jar of a mod, but what follows from a disk that failed once must not be kept.
 */
public final class WatchedSource implements ClassBytesSource {
	private final ClassBytesSource source;
	private volatile IOException failure;

	public WatchedSource(ClassBytesSource source) {
		this.source = source;
	}

	@Override
	public byte[] read(String internalName) throws IOException {
		try {
			return source.read(internalName);
		} catch (IOException e) {
			failure = new IOException("Could not read the class " + internalName + ": " + e.getMessage(), e);
			throw e;
		}
	}

	@Override
	public boolean contains(String internalName) throws IOException {
		try {
			return source.contains(internalName);
		} catch (IOException e) {
			failure = new IOException("Could not read the class " + internalName + ": " + e.getMessage(), e);
			throw e;
		}
	}

	/** Throws what a read failed with, if one did. */
	public void check() throws IOException {
		if (failure != null) throw new IOException(failure.getMessage(), failure);
	}
}
