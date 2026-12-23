package io.github.cmdralph.fabricatedfml.core.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class JsonTest {
	@Test
	void parsesAllValueTypes() throws Exception {
		Object v = Json.parse("{\"a\":1,\"b\":[true,false,null],\"c\":\"x\\ny\\u0041\",\"d\":-2.5e1,\"e\":{}}");
		Map<?, ?> m = (Map<?, ?>) v;
		assertEquals(new BigDecimal("1"), m.get("a"));
		assertEquals(java.util.Arrays.asList(true, false, null), m.get("b"));
		assertEquals("x\nyA", m.get("c"));
		assertEquals(0, new BigDecimal("-25").compareTo((BigDecimal) m.get("d")));
		assertEquals(Map.of(), m.get("e"));
	}

	@Test
	void toleratesCommentsTrailingCommasAndBom() throws Exception {
		Object v = Json.parse("﻿{ // comment\n \"a\": [1, 2,], /* block */ \"b\": 3, }");
		assertEquals(List.of(new BigDecimal(1), new BigDecimal(2)), ((Map<?, ?>) v).get("a"));
	}

	@Test
	void rejectsMalformedAndOversizedInput() {
		assertThrows(JsonException.class, () -> Json.parse("{\"a\":}"));
		assertThrows(JsonException.class, () -> Json.parse("[1,2"));
		assertThrows(JsonException.class, () -> Json.parse("{} extra"));
		assertThrows(JsonException.class, () -> Json.parse("\"unterminated"));
		assertThrows(JsonException.class, () -> Json.parse("[".repeat(100) + "]".repeat(100)), "depth limit");
		assertThrows(JsonException.class, () -> Json.parse("\"" + "x".repeat(100) + "\"", 50, 10), "length limit");
		assertThrows(JsonException.class, () -> Json.parse("{\"x\": 1e2147483647}"), "exponent limit");
		assertThrows(JsonException.class, () -> Json.parse("[1e-999999999]"), "exponent limit");
	}

	@Test
	void writeIsDeterministicAndRoundTrips() throws Exception {
		String json = "{\"z\":1,\"a\":[\"q\\\"uote\",{\"k\":false}],\"n\":null}";
		Object parsed = Json.parse(json);
		String written = Json.write(parsed, false);
		assertEquals(json, written);
		assertEquals(written, Json.write(Json.parse(Json.write(parsed, true)), false));
	}

	@Test
	void acceptsRawLineBreaksInStringsLikeGson() throws Exception {
		assertEquals(Map.of("description", "line one\nline two"), Json.parseObject("{\"description\": \"line one\nline two\"}"));
	}

	@Test
	void halfACharacterIsWrittenSoThatItCanBeEncodedAndReadBack() throws JsonException {
		for (String text : List.of("\uD800x", "x\uDC00", "\uD800", "\uDC00\uD800", "\uD83D\uDE00 fine")) {
			String json = Json.write(Map.of("k", text), false);
			assertTrue(StandardCharsets.UTF_8.newEncoder().canEncode(json), json);
			assertEquals(text, Json.parseObject(json).get("k"));
		}
		assertTrue(Json.write(Map.of("k", "\uD83D\uDE00"), false).contains("\uD83D\uDE00"));
	}

	/** What is counted before it is written must be enough. */
	@Test
	void theLengthOfATextIsAtLeastWhatItTakes() {
		StringBuilder text = new StringBuilder();
		for (char c = 0; c < 0x300; c++) text.append(c);
		text.append("\u2028\u2029\u20ac\ud800\ud83d\ude00\udc00\uffff");
		for (int i = 0; i < text.length(); i++) {
			String one = text.substring(i, i + 1);
			int written = Json.write(Map.of("", one), false).getBytes(StandardCharsets.UTF_8).length - Json.write(Map.of("", ""), false).length();
			assertTrue(Json.length(one) >= written, "character " + (int) one.charAt(0) + " takes " + written);
		}
		assertEquals(3, Json.length("abc"));
	}
}
