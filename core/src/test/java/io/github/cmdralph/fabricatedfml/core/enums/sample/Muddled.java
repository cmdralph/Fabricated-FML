package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IExtensibleEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IndexedEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.NamedEnum;

/** An enum that says one parameter is both the ordinal and the name. */
@IndexedEnum
@NamedEnum
public enum Muddled implements IExtensibleEnum {
	ONE(0);

	Muddled(int both) {
	}

	public static ExtensionInfo getExtensionInfo() {
		return new ExtensionInfo(false, 0, 0, null);
	}
}
