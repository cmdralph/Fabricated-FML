package io.github.cmdralph.fabricatedfml.core.enums.sample;

import io.github.cmdralph.fabricatedfml.core.enums.stub.ExtensionInfo;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IExtensibleEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.IndexedEnum;
import io.github.cmdralph.fabricatedfml.core.enums.stub.NamedEnum;

/** An enum whose name is no text and whose ordinal is no int. */
@NamedEnum(0)
@IndexedEnum(1)
public enum Mistyped implements IExtensibleEnum {
	ONE(1, 0);

	Mistyped(int name, long id) {
	}

	public static ExtensionInfo getExtensionInfo() {
		return new ExtensionInfo(false, 0, 0, null);
	}
}
