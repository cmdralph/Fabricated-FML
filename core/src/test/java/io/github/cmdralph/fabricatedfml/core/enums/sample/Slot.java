package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IExtensibleEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IndexedEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.NamedEnum;

/** An enum whose first parameter is the ordinal and whose second is a name that says whose it is. */
@IndexedEnum
@NamedEnum(1)
public enum Slot implements IExtensibleEnum {
	HEAD(0, "minecraft:head");

	public final int id;
	public final String key;

	Slot(int id, String key) {
		this.id = id;
		this.key = key;
	}

	public static ExtensionInfo getExtensionInfo() {
		return new ExtensionInfo(false, 0, 0, null);
	}
}
