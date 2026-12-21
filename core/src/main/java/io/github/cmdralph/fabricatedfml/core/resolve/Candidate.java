package io.github.cmdralph.fabricatedfml.core.resolve;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;

/** One jar whose metadata was read. {@code source} is what the player sees: {@code example-1.0.jar > nested.jar}. */
public record Candidate(ModFile file, String source, boolean nested) {
}
