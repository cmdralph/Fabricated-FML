package io.github.cmdralph.fabricatedfml.core.resolve;

/** A jar that doesn't load; the reason is meant for the player and holds the mods' own texts unescaped. */
public record Rejection(Candidate candidate, String reason) {
}
