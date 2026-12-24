package io.github.cmdralph.fabricatedfml.core.cache;

/**
 * A launch that trusted the cache, as it began like the last one that went well, goes another way: the cache is damaged, or
 * lost something. All is to be done again by one that reads the cache's files before it uses them.
 */
public final class UnlikeLastLaunch extends RuntimeException {
	private static final long serialVersionUID = 1L;

	UnlikeLastLaunch(String difference) {
		super(difference);
	}
}
