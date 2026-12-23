package io.github.cmdralph.fabricatedfml.core.enums.sample;

import java.util.EnumMap;

/** Code of the game that was compiled without the added constants. */
public final class Switches {
	private Switches() {
	}

	public static String describe(String name) {
		Colour colour = Colour.valueOf(name);
		EnumMap<Colour, String> map = new EnumMap<>(Colour.class);
		String found = switch (colour) {
			case RED -> "first";
			case GREEN -> "second";
			default -> "added";
		};
		map.put(colour, found);
		return map.get(colour);
	}
}
