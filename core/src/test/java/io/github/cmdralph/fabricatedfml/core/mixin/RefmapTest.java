package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class RefmapTest {
	private static Refmap parse(String json) throws JsonException {
		return Refmap.parse(json.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void resolvesAMixinsReferences() throws Exception {
		Refmap refmap = parse("{\"mappings\": {\"a.Mixin\": {\"tick\": \"La/B;tick()V\", \"tick(I)V\": \"run(I)V\", \"odd\": 3}}}");
		assertEquals("La/B;tick()V", refmap.resolve("a/Mixin", "tick"));
		assertEquals("run(I)V", refmap.resolve("a/Mixin", "tick (I)V"));
		assertEquals("odd", refmap.resolve("a/Mixin", "odd"));
		assertEquals("other", refmap.resolve("a/Mixin", "other"));
		assertEquals("tick", refmap.resolve("a/Other", "tick"));
	}

	@Test
	void aRefmapWithoutMappingsStandsForNothing() throws Exception {
		assertSame(Refmap.NONE, parse("{\"data\": {}}"));
		assertSame(Refmap.NONE, parse("{\"mappings\": []}"));
		assertThrows(JsonException.class, () -> parse("[]"));
	}

	@Test
	void theRefmapsOfAllOfAJarsConfigsAreAsked() {
		Map<String, String> files = Map.of("one.json", "{\"refmap\": \"first.json\"}", "two.json", "{\"refmap\": \"second.json\"}",
				"plain.json", "{}", "bad.json", "not json", "first.json", "{\"mappings\": {\"a/M\": {\"tick\": \"one\"}}}",
				"second.json", "{\"mappings\": {\"a/M\": {\"tick\": \"two\", \"save\": \"kept\"}, \"b/M\": {\"tick\": \"three\"}}}",
				"mixin.refmap.json", "{\"mappings\": {\"c/M\": {\"tick\": \"default\"}}}");
		References references = References.of(List.of("one.json", "two.json", "plain.json", "bad.json", "absent.json"),
				name -> files.containsKey(name) ? files.get(name).getBytes(StandardCharsets.UTF_8) : null);
		assertEquals("one", references.resolve("a/M", "tick"));
		assertEquals("kept", references.resolve("a/M", "save"));
		assertEquals("three", references.resolve("b/M", "tick"));
		// A config that names none has the one that Mixin looks for.
		assertEquals("default", references.resolve("c/M", "tick"));
		assertEquals("tick", references.resolve("d/M", "tick"));
	}

	@Test
	void whereNoRefmapCanBeReadAStringStandsForItself() {
		References references = References.of(List.of("one.json"),
				name -> name.equals("one.json") ? "{\"refmap\": \"r.json\"}".getBytes(StandardCharsets.UTF_8) : "[]".getBytes(StandardCharsets.UTF_8));
		assertEquals("tick", references.resolve("a/M", "tick"));
	}
}
