package io.github.cmdralph.fabricatedfml.core.mixin;

import io.github.cmdralph.fabricatedfml.core.Fence;

/** A limit on the work a jar may cause, so that none can keep the check busy without end. */
final class Budget {
	private long left;

	/** For the work on one jar's mixins: instructions, members and characters looked at; large mods' need a small part of it. */
	Budget() {
		this(50_000_000L);
	}

	Budget(long limit) {
		left = limit;
	}

	void spend(long amount) {
		Fence.check();
		left -= amount;
		if (left < 0) throw new Exhausted();
	}

	/** Whether more was asked for than there was, so that something was left out. */
	boolean isSpent() {
		return left < 0;
	}

	/** Thrown where the work runs past the limit. */
	static final class Exhausted extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}
}
