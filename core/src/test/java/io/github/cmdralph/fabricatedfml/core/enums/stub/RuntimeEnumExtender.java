package io.github.cmdralph.fabricatedfml.core.enums.stub;

public final class RuntimeEnumExtender {
	private RuntimeEnumExtender() {
	}

	public static String validateNameParameter(String name, String mod) {
		if (!name.startsWith(mod + ":")) throw new IllegalArgumentException("not " + mod + "'s name: " + name);
		return name;
	}
}
