package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;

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
}
