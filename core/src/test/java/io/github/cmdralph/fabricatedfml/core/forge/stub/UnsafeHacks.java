package io.github.cmdralph.fabricatedfml.core.forge.stub;

import java.util.ArrayList;
import java.util.List;

/** Notes whose caches would be cleared. */
public final class UnsafeHacks {
	public static final List<Class<?>> CLEANED = new ArrayList<>();

	private UnsafeHacks() {
	}

	public static void cleanEnumCache(Class<?> type) {
		CLEANED.add(type);
	}
}
