package io.github.cmdralph.fabricatedfml.core.mixin;

/** A limit on the work one config may cause, so that no jar can keep the check busy without end. */
final class Budget {
	/** Instructions, members and characters looked at; a large mod's configs need a small part of it. */
	private long left = 50_000_000L;

	void spend(long amount) {
		left -= amount;
		if (left < 0) throw new Exhausted();
	}

	/** Thrown where the work runs past the limit. */
	static final class Exhausted extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}
}
