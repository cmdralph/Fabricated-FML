package io.github.cmdralph.fabricatedfml.core.forge;

/** The game that classes are loaded into, which decides what Forge takes out of them. */
public enum Side {
	CLIENT("CLIENT"), SERVER("DEDICATED_SERVER");

	/** The name of Forge's {@code Dist} constant, which {@code @OnlyIn} and messages use. */
	final String dist;

	Side(String dist) {
		this.dist = dist;
	}
}
