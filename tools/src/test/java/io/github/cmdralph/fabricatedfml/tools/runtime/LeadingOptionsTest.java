package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class LeadingOptionsTest {
	@Test
	void whatStandsAheadIsTakenAndTheRestIsLeft() {
		LeadingOptions options = LeadingOptions.of(new String[] {"--rules", "a.rules", "out", "--not"}, Set.of("rules"));
		assertEquals(Map.of("rules", "a.rules"), options.named());
		assertArrayEquals(new String[] {"out", "--not"}, options.rest());
		assertEquals(Map.of(), LeadingOptions.of(new String[] {"out"}, Set.of("rules")).named());
	}

	@Test
	void anOptionThatIsUnknownGivenTwiceOrWithoutAValueFails() {
		for (List<String> wrong : List.of(List.of("--other", "a"), List.of("--rules", "a", "--rules", "b"), List.of("--rules"))) {
			assertThrows(IllegalArgumentException.class, () -> LeadingOptions.of(wrong.toArray(String[]::new), Set.of("rules")), wrong.toString());
		}
	}
}
