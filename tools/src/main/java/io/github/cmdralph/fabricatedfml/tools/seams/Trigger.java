package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.Comparator;
import java.util.List;

/**
 * What a mod does that makes it need a hook.
 *
 * @param name   an event or another API class; a kind of data file; a member as {@code owner.name}, or as
 *               {@code owner.name(args)ret} for a method that reaches state; or an override as {@code name(args)ret}
 * @param on     for an override, the classes below which a mod's method of that name is one; else empty
 * @param family the seam the trigger names: what is implemented as one thing
 */
record Trigger(Type type, String name, List<String> on, String family) implements Comparable<Trigger> {
	enum Type {
		/** The mod names the event, one below it, or listens to one above it. */
		EVENT,
		/** An event posted to fill what the hook reads: matched like an event, but only near the hook. */
		REGISTRATION,
		/** The mod overrides a method of an extension interface. */
		EXTENSION,
		/** The mod overrides a method the patches add to a game class. */
		OVERRIDE,
		/** The mod names an API class. */
		CLASS,
		/** The mod uses a static field of the platform. */
		MEMBER,
		/** The mod uses a key to a feature, such as a capability or a registry: the hook is that feature's too. */
		KEY,
		/** The mod uses a method the patches add to a game class for the state the hook touches. */
		STATE,
		/** The mod ships data files the platform reads. */
		DATA;

		String label() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	private static final Comparator<Trigger> ORDER = Comparator.comparing(Trigger::type).thenComparing(Trigger::name)
			.thenComparing(Trigger::family).thenComparing(trigger -> String.join(" ", trigger.on()));

	Trigger {
		on = List.copyOf(on);
	}

	static Trigger of(Type type, String name, String family) {
		return new Trigger(type, name, List.of(), family);
	}

	/** Whether the mod's use is a call of one constructor of a class, which {@code <init>} alone doesn't tell. */
	boolean isConstructor() {
		return isConstructor(name);
	}

	/** @param name a trigger as {@code hooks.json} has it */
	static boolean isConstructor(String name) {
		return name.contains(".<init>(");
	}

	@Override
	public int compareTo(Trigger other) {
		return ORDER.compare(this, other);
	}
}
