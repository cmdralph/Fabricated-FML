package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.List;

/**
 * The compatibility levels by which Fabric Loader has Mixin run a mod's mixins, numbered as Mixin numbers them: the Mixin
 * release whose rules they are. Those named here are the ones where Mixin 0.17.5 does something that changes what is told of
 * a mixin.
 */
public final class MixinLevel {
	/** For a mod that accepts a Loader below 0.12.0. */
	public static final int OLDEST = 9002;
	/** The newer walk through a method, and slices that bound the loads and stores looked for. */
	public static final int V0_10_0 = 10000;
	/** A shifted {@code @At} keeps its specifier. */
	public static final int V0_16_5 = 16005;
	/** Arguments start with the names of the parameters. */
	public static final int V0_17_0 = 17000;
	/** Injection points are found before the initialisers of fields are merged. */
	public static final int V0_17_1 = 17001;
	public static final int LATEST = 17005;

	/** A level, and the lowest Fabric Loader that a mod has to hold out for to be given it. */
	public record Since(int level, String loader) {
	}

	/** Highest first, as Loader's {@code FabricMixinVersions} has them. */
	public static final List<Since> LOADERS = List.of(new Since(LATEST, "0.20.0"), new Since(17004, "0.19.4"), new Since(V0_17_1, "0.19.0"),
			new Since(V0_17_0, "0.18.4"), new Since(V0_16_5, "0.17.3"), new Since(14000, "0.16.0"), new Since(V0_10_0, "0.12.0-"));

	private MixinLevel() {
	}
}
