package io.github.cmdralph.fabricatedfml.core.resolve;

import io.github.cmdralph.fabricatedfml.core.Lines;

/** A jar that doesn't load; the reason is meant for the player and holds the mods' own texts, so it is made one line. */
public record Rejection(Candidate candidate, String reason) {
	public Rejection {
		reason = Lines.clean(reason, 8000);
	}
}
