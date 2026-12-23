package io.github.cmdralph.fabricatedfml.core.metadata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class VersionMemoryTest {
	/** Asked twice, in turn, so that an answer that was kept for another pair would show. */
	@Test
	void whatIsRememberedIsWhatWasFound() throws MetadataException {
		List<String> versions = List.of("1", "1.0", "1.5", "2-beta", "2", "10");
		VersionMemory.Library memory = new VersionMemory().of("a");
		for (int round = 0; round < 2; round++) {
			for (String version : versions) {
				for (String range : List.of("[1,2)", "[1.5]", "", "[2,)")) assertEquals(Versions.matches(range, version), memory.holds(range, version), range + " " + version);
				for (String other : versions) assertEquals(Versions.compare(version, other) > 0, memory.isNewer(version, other), version + " " + other);
				assertEquals(false, memory.holds("[[", version));
			}
		}
	}

	@Test
	void theRangesThatHoldAVersionCountTogether() {
		VersionMemory.Library memory = new VersionMemory().of("a");
		for (int round = 0; round < 2; round++) {
			assertArrayEquals(new long[] {5, 7, 2}, memory.count(Map.of("[1,2]", 5L, "[2,)", 2L, "[[", 9L), List.of("1", "2", "3")));
		}
	}
}
