package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class CopiedCodeTest {
	@Test
	void findsTheLongestSharedRun() {
		assertEquals(3, CopiedCode.longestRun(List.of("a", "b", "c", "d"), List.of("x", "a", "b", "c", "y", "d")));
		assertEquals(0, CopiedCode.longestRun(List.of("a"), List.of("b")));
	}
}
