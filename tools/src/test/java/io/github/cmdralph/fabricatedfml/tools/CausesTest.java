package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

class CausesTest {
	private static final ClassIndex NONE = new ClassIndex(name -> null);

	private static Map<String, Object> entry(String key, String needs) {
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("key", key);
		entry.put("detail", "lacks " + needs);
		entry.put("needs", needs);
		return entry;
	}

	@Test
	void namesWhatTheLineOfNeedsEndsAt() {
		List<Map<String, Object>> entries = List.of(entry("a#one()V", "a.two()V"), entry("a#two()V", "b"));
		Causes.explain(entries, Map.of(), Map.of("b", new Causes.Cause("no such class", null)), NONE);
		assertEquals("lacks a.two()V; first, b is left out: no such class", entries.get(0).get("detail"));
		assertEquals("lacks b; first, b is left out: no such class", entries.get(1).get("detail"));
	}

	@Test
	void stopsWhereTwoNeedEachOtherAndWhereNothingSaysWhy() {
		List<Map<String, Object>> entries = List.of(entry("a#one()V", "a.two()V"), entry("a#two()V", "a.one()V"), entry("a#three()V", "c"));
		Causes.explain(entries, Map.of(), Map.of(), NONE);
		assertEquals("lacks a.two()V; first, a#two()V is left out: lacks a.one()V", entries.get(0).get("detail"));
		assertEquals("lacks c", entries.get(2).get("detail"));
	}
}
