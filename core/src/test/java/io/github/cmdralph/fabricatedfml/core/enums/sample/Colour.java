package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IExtensibleEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.NetworkedEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.ReservedConstructor;

@NetworkedEnum(NetworkedEnum.NetworkCheck.CLIENTBOUND)
public enum Colour implements IExtensibleEnum {
	RED("red", 1), GREEN("green", 2);

	public final String text;
	public final int number;

	Colour(String text, int number) {
		this.text = text;
		this.number = number;
	}

	@ReservedConstructor
	Colour(int reserved) {
		this("reserved", reserved);
	}

	/** One of each kind of parameter that a file can write. */
	Colour(boolean flag, char letter, byte small, short middle, int whole, long large, float part, double fine, String text, Object none) {
		this(flag + " " + letter + " " + small + " " + middle + " " + whole + " " + large + " " + part + " " + fine + " " + text + " " + none, whole);
	}

	public static ExtensionInfo getExtensionInfo() {
		return new ExtensionInfo(false, 0, 0, NetworkedEnum.NetworkCheck.CLIENTBOUND);
	}
}
