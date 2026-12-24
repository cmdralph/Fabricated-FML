package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** The answers are those of {@code LoaderBridge.mixinLevel}, which asks Fabric Loader. */
class LoaderRangeTest {
	@Test
	void aModThatAcceptsALoaderBelowTwelveGoesByTheOldestRules() throws JsonException {
		for (String old : List.of("", "\"depends\": {\"minecraft\": \">=1.20\"}", "\"depends\": {\"fabricloader\": \"*\"}",
				"\"depends\": {\"fabricloader\": \">=0.4.0\"}", "\"depends\": {\"fabricloader\": \">=0.8.0\"}",
				"\"depends\": {\"fabricloader\": \">=0.11.7\"}", "\"depends\": {\"fabricloader\": \"<0.19\"}",
				"\"depends\": {\"fabricloader\": \">0.11.9 <0.12.1\"}", "\"depends\": {\"fabricloader\": \"0.11.x\"}",
				"\"depends\": {\"fabricloader\": \"0.x\"}", "\"depends\": {\"fabricloader\": \"^0.11\"}",
				"\"depends\": {\"fabricloader\": \"~0.11.3\"}", "\"depends\": {\"fabricloader\": \"=0.9.2+build.200\"}",
				"\"depends\": {\"fabric-loader\": \">=0.11\"}", "\"depends\": {\"fabricloader\": [\">=0.16\", \"0.11.x\"]}",
				"\"recommends\": {\"fabricloader\": \">=0.19\"}", "\"breaks\": {\"fabricloader\": \"<0.10\"}",
				"\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"0.12.x\"}",
				"\"breaks\": {\"fabricloader\": [\"<0.10\", \"~0.10\"]}", "\"breaks\": {\"fabricloader\": \"0.x\"}")) {
			assertEquals(9002, level(old), old);
		}
	}

	@Test
	void theLowestLoaderThatAModAcceptsSaysItsRules() throws JsonException {
		Map<String, Integer> levels = new LinkedHashMap<>();
		levels.put("\"depends\": {\"fabricloader\": \">=0.12\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.12.0-\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.14 <0.16\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \"^0.15\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \"~0.14.21\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \"0.15.x\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": [\">=0.16\", \"0.15.x\"]}", 10000);
		levels.put("\"breaks\": {\"fabricloader\": \"<0.14\"}", 10000);
		levels.put("\"breaks\": {\"fabricloader\": [\"<0.10\", \">=0.10 <0.13\"]}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"<0.15\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.16\"}", 14000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.17.3\"}", 16005);
		levels.put("\"depends\": {\"fabricloader\": \">=0.18.4\"}", 17000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.19.0-beta\"}", 17000);
		levels.put("\"depends\": {\"fabricloader\": \">0.19.0\"}", 17001);
		levels.put("\"depends\": {\"fabric-loader\": \">=0.19.5\"}", 17004);
		levels.put("\"depends\": {\"fabricloader\": \">=0.20\"}", 17005);
		levels.put("\"depends\": {\"fabricloader\": \">=0.17.3\"}, \"breaks\": {\"fabricloader\": \"~0.18\"}", 16005);
		levels.put("\"breaks\": {\"fabricloader\": \"<=0.18.4\"}", 17000);
		for (Map.Entry<String, Integer> expected : levels.entrySet()) {
			assertEquals(expected.getValue(), level(expected.getKey()), expected.getKey());
		}
	}

	@Test
	void aModThatAcceptsNoLoaderHasNoRules() {
		for (String none : List.of("\"depends\": {\"fabricloader\": \">=0.19 <0.18\"}", "\"breaks\": {\"fabricloader\": \"*\"}")) {
			assertThrows(IllegalStateException.class, () -> level(none), none);
		}
	}

	private static int level(String relations) throws JsonException {
		return LoaderRange.level(Json.parseObject("{\"id\": \"mod\"" + (relations.isEmpty() ? "" : ", " + relations) + "}"));
	}
}
