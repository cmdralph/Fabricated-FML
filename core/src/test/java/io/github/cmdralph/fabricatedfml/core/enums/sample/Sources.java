package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.Calls;
import io.github.cmdralph.fabricatedfml.core.enums.stub.EnumProxy;

/** A mod's class that gives the arguments. */
public final class Sources {
	public static final EnumProxy<Colour> COLOUR = new EnumProxy<>(Colour.class, "proxied", 7);
	public static final EnumProxy<Slot> SLOT = new EnumProxy<>(Slot.class, -1, "other:slot");

	static {
		Calls.LOG.add("sources");
	}

	public static Object colour(int index, Class<?> type) {
		Calls.LOG.add(index + " " + type.getName());
		return type == int.class ? (Object) 9 : "computed";
	}

	public static Object shade(int index, Class<?> type) {
		return type == String.class ? "shady" : (Mixer) (amount, more) -> amount * 2 + (int) more;
	}

	private Sources() {
	}
}
