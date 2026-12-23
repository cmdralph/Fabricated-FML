package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IExtensibleEnum;

/** An enum whose constants each have their own body, as some of the game's do before the platform changes them. */
public enum Shade implements IExtensibleEnum {
	LIGHT("light") {
		@Override
		public int mix(int amount, long more) {
			return amount + 1;
		}
	};

	public final String name;

	Shade(String name) {
		this.name = name;
	}

	public abstract int mix(int amount, long more);

	public static ExtensionInfo getExtensionInfo() {
		return new ExtensionInfo(false, 0, 0, null);
	}
}
