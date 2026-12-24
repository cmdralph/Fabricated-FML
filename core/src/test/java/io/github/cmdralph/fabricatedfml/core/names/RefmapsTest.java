package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class RefmapsTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/ListTag game/class_2
			m m_1_ method_1
			o game/ListTag add (I)V method_30
			""");
	private static final Selectors SELECTORS = new Selectors(NAMES, type -> type.equals("mod/Mixin") ? List.of("game/ListTag") : List.of());

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	@Test
	void valuesAreRenamedInTheMappingsAndAllDataAndKeysStay() throws JsonException {
		byte[] refmap = bytes("""
				{"mappings": {"mod/Mixin": {"m_1_": "Lgame/Side;m_1_()V", "add": "add(I)V", "game/Side": "game/Side", "n": 5}, "mod/Bad": 1},
				 "data": {"searge": {"mod/Mixin": {"m_1_": "m_1_"}}, "named:intermediary": {"mod/Mixin": {"add": "add(I)V"}}}}
				""");
		assertEquals("{\"mappings\":{\"mod/Mixin\":{\"m_1_\":\"Lgame/class_1;method_1()V\",\"add\":\"method_30(I)V\",\"game/Side\":\"game/class_1\"}},"
				+ "\"data\":{\"searge\":{\"mod/Mixin\":{\"m_1_\":\"method_1\"}},\"named:intermediary\":{\"mod/Mixin\":{\"add\":\"method_30(I)V\"}}}}",
				new String(Refmaps.rename(refmap, SELECTORS), StandardCharsets.UTF_8));
	}

	@Test
	void aRefmapThatNamesNothingOfTheGameIsNotTouched() throws JsonException {
		byte[] refmap = bytes("{ \"mappings\": { \"mod/Mixin\": { \"run\": \"Lmod/Own;run()V\" } } }");
		assertSame(refmap, Refmaps.rename(refmap, SELECTORS));
	}

	@Test
	void theMappingsOfAllRefmapsAreReadByClass() throws JsonException {
		Map<String, Map<String, String>> references = new HashMap<>();
		Refmaps.read(bytes("{\"mappings\": {\"mod.Mixin\": {\"a\": \"b\"}}}"), references);
		Refmaps.read(bytes("{\"mappings\": {\"mod/Mixin\": {\"c\": \"d\"}}}"), references);
		Refmaps.read(bytes("{}"), references);
		assertEquals(Map.of("mod/Mixin", Map.of("a", "b", "c", "d")), references);
	}

	@Test
	void whatIsNoRefmapIsAnError() {
		assertThrows(JsonException.class, () -> Refmaps.rename(bytes("[1]"), SELECTORS));
		assertThrows(JsonException.class, () -> Refmaps.read(bytes("{"), new HashMap<>()));
	}
}
