package io.github.cmdralph.fabricatedfml.core.forge.stub;

import java.util.Arrays;

/** The one method of the library's that the written code calls. */
public final class ArrayUtils {
	private ArrayUtils() {
	}

	public static <T> T[] add(T[] array, T element) {
		T[] longer = Arrays.copyOf(array, array.length + 1);
		longer[array.length] = element;
		return longer;
	}
}
