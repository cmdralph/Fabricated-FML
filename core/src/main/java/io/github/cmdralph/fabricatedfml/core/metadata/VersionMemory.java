package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Answers about versions, remembered: those of what mods bundle are weighed again at every step of settling the mods, and
 * long ones take a while. An answer takes two bits, so that even the many of a crafted jar are few to keep.
 */
public final class VersionMemory {
	private final Answers held = new Answers();
	private final Answers newer = new Answers();

	/** Whether a version is in a range; none is in a broken one. */
	public boolean holds(String range, String version) {
		return held.of(range, version, () -> {
			try {
				return Versions.matches(range, version);
			} catch (MetadataException e) {
				return false;
			}
		});
	}

	public boolean isNewer(String version, String other) {
		return newer.of(version, other, () -> Versions.compare(version, other) > 0);
	}

	/** Of pairs of texts. */
	private static final class Answers {
		private final Map<String, Integer> numbers = new HashMap<>();
		private final Map<String, BitSet> byFirst = new HashMap<>();

		boolean of(String first, String second, BooleanSupplier question) {
			int number = numbers.computeIfAbsent(second, text -> 2 * numbers.size());
			BitSet answers = byFirst.computeIfAbsent(first, text -> new BitSet());
			if (!answers.get(number)) {
				answers.set(number + 1, question.getAsBoolean());
				answers.set(number);
			}
			return answers.get(number + 1);
		}
	}
}
