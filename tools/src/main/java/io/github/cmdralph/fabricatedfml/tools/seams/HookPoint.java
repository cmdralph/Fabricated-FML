package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.Comparator;
import java.util.Map;

/**
 * A use of the platform that the patches put into a method vanilla has.
 *
 * @param owner  the class of the method
 * @param method the method as {@code name(args)ret}
 * @param hook   what it uses, by the class that declares it
 * @param hits   what a mod can do about it, with how many calls away it lies
 */
record HookPoint(String owner, String method, Ref hook, Map<Trigger, Integer> hits) implements Comparable<HookPoint> {
	private static final Comparator<HookPoint> ORDER = Comparator.comparing(HookPoint::owner).thenComparing(HookPoint::method)
			.thenComparing(HookPoint::hook);

	String at() {
		return owner + "#" + method;
	}

	@Override
	public int compareTo(HookPoint other) {
		return ORDER.compare(this, other);
	}
}
