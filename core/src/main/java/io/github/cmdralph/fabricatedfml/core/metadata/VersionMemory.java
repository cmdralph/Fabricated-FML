package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Answers about versions, remembered: those of what mods bundle are weighed again at every step of settling the mods, and
 * long ones take a while. An answer takes two bits, and each library has its own, so that even the many of crafted jars are
 * few to keep. When there are too many all the same, they are forgotten.
 */
public final class VersionMemory {
	private static final long MAX_BITS = 1L << 29;
	/** About what an empty row takes. */
	private static final int ROW = 1024;

	private final Map<String, Library> libraries = new HashMap<>();
	private long bits;

	/** What is known of the versions of one library or mod language. */
	public Library of(String library) {
		if (isFull()) {
			libraries.clear();
			bits = 0;
		}
		return libraries.computeIfAbsent(library, name -> new Library());
	}

	private boolean isFull() {
		return bits >= MAX_BITS;
	}

	public final class Library {
		private final Map<String, Integer> numbers = new HashMap<>();
		private final Map<String, BitSet> held = new HashMap<>();
		private final Map<String, BitSet> newer = new HashMap<>();

		private Library() {
		}

		/** Whether a version is in a range; none is in a broken one. */
		public boolean holds(String range, String version) {
			return holds(row(held, range), range, version, number(version));
		}

		/** For each version, what those of the ranges that hold it count together. */
		public long[] count(Map<String, Long> ranges, List<String> versions) {
			int[] numbered = versions.stream().mapToInt(this::number).toArray();
			long[] counts = new long[numbered.length];
			ranges.forEach((range, weight) -> {
				BitSet row = row(held, range);
				for (int i = 0; i < numbered.length; i++) {
					if (holds(row, range, versions.get(i), numbered[i])) counts[i] += weight;
				}
			});
			return counts;
		}

		public boolean isNewer(String version, String other) {
			BitSet row = row(newer, version);
			int number = number(other);
			return row.get(number) ? row.get(number + 1) : keep(row, number, Versions.compare(version, other) > 0);
		}

		private boolean holds(BitSet row, String range, String version, int number) {
			if (row.get(number)) return row.get(number + 1);
			try {
				return keep(row, number, Versions.matches(range, version));
			} catch (MetadataException e) {
				return keep(row, number, false);
			}
		}

		private int number(String version) {
			return numbers.computeIfAbsent(version, text -> 2 * numbers.size());
		}

		private BitSet row(Map<String, BitSet> rows, String first) {
			BitSet row = rows.get(first);
			if (row != null) return row;
			row = new BitSet();
			if (!isFull()) {
				rows.put(first, row);
				bits += ROW;
			}
			return row;
		}

		private boolean keep(BitSet row, int number, boolean answer) {
			if (!isFull()) {
				int size = row.size();
				row.set(number + 1, answer);
				row.set(number);
				bits += row.size() - size;
			}
			return answer;
		}
	}
}
